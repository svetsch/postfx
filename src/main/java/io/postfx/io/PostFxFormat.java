package io.postfx.io;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.postfx.BuildInfo;
import io.postfx.engine.JsonUtil;
import io.postfx.model.Auth;
import io.postfx.model.Collection;
import io.postfx.model.Environment;
import io.postfx.model.Folder;
import io.postfx.model.Ids;
import io.postfx.model.Item;
import io.postfx.model.RequestItem;

import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Native PostFX collection file ({@code *.postfx.json}): the collection exactly as PostFX stores it (checks,
 * extractors, folder auth, scripts, OAuth 2.0 / OpenID Connect settings, docs), optionally with environments.
 * <pre>
 * { "postfx": { "format": "collection", "version": 1, "app": "0.8.1", "exported": "2026-12-04T13:00:00+01:00" },
 *   "collection": { "kind": "collection", "name": "...", "items": [...] },
 *   "environments": [ { "name": "Dev", "values": [...] } ] }
 * </pre>
 */
public final class PostFxFormat {
    public static final String FORMAT = "collection";
    public static final int VERSION = 1;
    public static final String EXTENSION = ".postfx.json";

    private PostFxFormat() {}

    public static class Options {
        /** Environments written next to the collection. */
        public List<Environment> environments = new ArrayList<>();
        /** Removes OAuth 2.0 / OpenID Connect access, refresh and ID tokens (they are personal and expire). */
        public boolean removeTokens = true;
        /** Replaces the values of secret variables by an empty string. */
        public boolean removeSecrets;
    }

    public static boolean isPostFx(JsonNode n) {
        return n != null && n.path("postfx").isObject() && n.path("collection").isObject();
    }

    /** The legacy form: a bare collection as stored in the workspace file. */
    public static boolean isBareCollection(JsonNode n) {
        return n != null && "collection".equals(n.path("kind").asText()) && n.has("items");
    }

    public static ObjectNode export(Collection c, Options o) {
        Collection copy = JsonUtil.copy(c);
        List<Environment> envs = new ArrayList<>();
        for (Environment e : o.environments) envs.add(JsonUtil.copy(e));
        if (o.removeTokens) forEachAuth(copy, a -> {
            if (a.oauth2 != null) a.oauth2.clearToken();
        });
        if (o.removeSecrets) {
            copy.variables.forEach(kv -> {
                if ("secret".equals(kv.type)) kv.value = "";
            });
            envs.forEach(e -> e.values.forEach(kv -> {
                if ("secret".equals(kv.type)) kv.value = "";
            }));
        }
        ObjectNode root = JsonUtil.MAPPER.createObjectNode();
        ObjectNode header = root.putObject("postfx");
        header.put("format", FORMAT);
        header.put("version", VERSION);
        header.put("app", BuildInfo.version());
        header.put("exported", OffsetDateTime.now().withNano(0).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME));
        root.set("collection", JsonUtil.MAPPER.valueToTree(copy));
        if (!envs.isEmpty()) {
            ArrayNode arr = root.putArray("environments");
            for (Environment e : envs) arr.add(JsonUtil.MAPPER.valueToTree(e));
        }
        return root;
    }

    public static String exportText(Collection c, Options o) {
        return JsonUtil.toPrettyJson(export(c, o));
    }

    /** Reads a PostFX file (or a bare collection) into the result. */
    public static void read(JsonNode n, ImportResult result) {
        if (isBareCollection(n)) {
            result.collections.add(JsonUtil.MAPPER.convertValue(n, Collection.class));
            return;
        }
        JsonNode header = n.path("postfx");
        if (!FORMAT.equals(header.path("format").asText(FORMAT))) {
            throw new IllegalArgumentException("Unsupported PostFX file: " + header.path("format").asText());
        }
        if (header.path("version").asInt(VERSION) > VERSION) {
            result.warnings.add("This file was written by a newer PostFX (" + header.path("app").asText("?")
                    + "): unknown settings are ignored");
        }
        result.collections.add(JsonUtil.MAPPER.convertValue(n.get("collection"), Collection.class));
        for (JsonNode e : n.path("environments")) result.environments.add(JsonUtil.MAPPER.convertValue(e, Environment.class));
    }

    /**
     * Gives new ids to the collection, its folders and requests, and the environments, when one of them is already
     * used (the same file imported twice, or exported and imported back into the same workspace).
     */
    public static boolean renewIdsIfUsed(ImportResult r, Set<String> usedIds) {
        Set<String> incoming = new HashSet<>();
        for (Collection c : r.collections) collectIds(c, incoming);
        for (Environment e : r.environments) incoming.add(e.id);
        if (incoming.stream().noneMatch(usedIds::contains)) return false;
        for (Collection c : r.collections) renew(c);
        for (Environment e : r.environments) e.id = Ids.newId();
        return true;
    }

    public static void collectIds(Item item, Set<String> out) {
        out.add(item.id);
        if (item instanceof Folder f) for (Item child : f.items) collectIds(child, out);
    }

    private static void renew(Item item) {
        item.id = Ids.newId();
        if (item instanceof Folder f) for (Item child : f.items) renew(child);
    }

    private static void forEachAuth(Item item, java.util.function.Consumer<Auth> action) {
        if (item instanceof Folder f) {
            if (f.auth != null) action.accept(f.auth);
            for (Item child : f.items) forEachAuth(child, action);
        } else if (item instanceof RequestItem r && r.request.auth != null) {
            action.accept(r.request.auth);
        }
    }
}
