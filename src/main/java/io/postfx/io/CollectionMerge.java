package io.postfx.io;

import io.postfx.engine.JsonUtil;
import io.postfx.model.Auth;
import io.postfx.model.AuthType;
import io.postfx.model.BodyMode;
import io.postfx.model.Check;
import io.postfx.model.Collection;
import io.postfx.model.Extractor;
import io.postfx.model.Folder;
import io.postfx.model.Ids;
import io.postfx.model.Item;
import io.postfx.model.RequestItem;
import io.postfx.model.ResponseExample;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Merges an imported collection into an existing one, typically a new version of the same
 * Postman collection or OpenAPI document.
 * <ul>
 *   <li>Folders match by id or name, requests by id, name or method + URL, within the same folder.</li>
 *   <li>A matched request takes what the import defines: method, URL, body, auth, description,
 *       scripts; headers, path variables and disabled parameters are merged by name; checks,
 *       extractors (by variable) and response examples (by name) are added to the local ones.</li>
 *   <li>What the import leaves empty (no body, inherited auth, no script, an empty variable value)
 *       keeps the local value, and folders and requests only in the workspace are kept.</li>
 *   <li>Imported folders and requests with no match are added at the same place.</li>
 * </ul>
 */
public final class CollectionMerge {

    /** Outcome of merging one imported collection. */
    public record Merged(Collection target, int added, int updated) {
        @Override
        public String toString() {
            List<String> parts = new ArrayList<>();
            if (added > 0) parts.add(added + " new request" + (added == 1 ? "" : "s"));
            if (updated > 0) parts.add(updated + " updated");
            return target.name + " (" + (parts.isEmpty() ? "no change" : String.join(", ", parts)) + ")";
        }
    }

    private int added, updated;
    private final Set<String> usedIds;

    private CollectionMerge(Set<String> usedIds) {
        this.usedIds = usedIds;
    }

    /** The existing collection an imported one would be merged into (same id or same name), or null. */
    public static Collection find(List<Collection> existing, Collection in) {
        for (Collection c : existing) if (c.id != null && c.id.equals(in.id)) return c;
        String name = EnvironmentMerge.key(in.name);
        if (name.isEmpty()) return null;
        for (Collection c : existing) if (EnvironmentMerge.key(c.name).equals(name)) return c;
        return null;
    }

    /**
     * Merges {@code in} into {@code target}. {@code workspace} lists every collection of the
     * workspace, so that added items never reuse an id that is already taken.
     */
    public static Merged merge(Collection target, Collection in, List<Collection> workspace) {
        Set<String> used = new HashSet<>();
        for (Collection c : workspace) PostFxFormat.collectIds(c, used);
        PostFxFormat.collectIds(target, used);
        CollectionMerge m = new CollectionMerge(used);
        EnvironmentMerge.mergeKeyValues(target.variables, in.variables);
        m.mergeFolder(target, in, true);
        return new Merged(target, m.added, m.updated);
    }

    private void mergeFolder(Folder target, Folder in, boolean root) {
        if (!blank(in.description)) target.description = in.description;
        if (definesAuth(in.auth, root)) target.auth = in.auth;
        if (!blank(in.preRequestScript)) target.preRequestScript = in.preRequestScript;
        if (!blank(in.testScript)) target.testScript = in.testScript;
        Set<Item> matched = new HashSet<>();
        for (Item child : in.items) {
            Item local = match(target.items, child, matched);
            if (local == null) {
                renewTakenIds(child);
                target.items.add(child);
                added += countRequests(child);
            } else {
                matched.add(local);
                if (local instanceof Folder f) mergeFolder(f, (Folder) child, false);
                else mergeRequest((RequestItem) local, (RequestItem) child);
            }
        }
    }

    private void mergeRequest(RequestItem target, RequestItem in) {
        String before = JsonUtil.toJson(target);
        target.request.method = in.request.method;
        target.request.url = in.request.url;
        EnvironmentMerge.mergeKeyValues(target.request.headers, in.request.headers);
        EnvironmentMerge.mergeKeyValues(target.request.pathVariables, in.request.pathVariables);
        EnvironmentMerge.mergeKeyValues(target.request.disabledParams, in.request.disabledParams);
        if (in.request.body != null && in.request.body.mode != BodyMode.NONE) target.request.body = in.request.body;
        if (in.request.auth != null && in.request.auth.type != AuthType.INHERIT) target.request.auth = in.request.auth;
        if (!blank(in.description)) target.description = in.description;
        if (!blank(in.preRequestScript)) target.preRequestScript = in.preRequestScript;
        if (!blank(in.testScript)) target.testScript = in.testScript;
        for (Check c : in.checks) {
            if (target.checks.stream().noneMatch(x -> x.describe().equals(c.describe()))) target.checks.add(c);
        }
        for (Extractor e : in.extractors) {
            target.extractors.removeIf(x -> x.variable.equals(e.variable));
            target.extractors.add(e);
        }
        for (ResponseExample x : in.examples) {
            int i = indexOfExample(target.examples, x.name);
            if (i < 0) target.examples.add(x);
            else {
                x.id = target.examples.get(i).id;
                target.examples.set(i, x);
            }
        }
        if (!before.equals(JsonUtil.toJson(target))) updated++;
    }

    /** The local sibling matching an imported item: same id, else same name, else (requests) same method and URL. */
    private static Item match(List<Item> locals, Item in, Set<Item> taken) {
        boolean folder = in instanceof Folder;
        List<Item> candidates = locals.stream()
                .filter(i -> (i instanceof Folder) == folder && !taken.contains(i)).toList();
        for (Item i : candidates) if (i.id != null && i.id.equals(in.id)) return i;
        String name = EnvironmentMerge.key(in.name);
        if (!name.isEmpty()) for (Item i : candidates) if (EnvironmentMerge.key(i.name).equals(name)) return i;
        if (in instanceof RequestItem r) {
            for (Item i : candidates) {
                RequestItem l = (RequestItem) i;
                if (l.request.method.equalsIgnoreCase(r.request.method) && l.request.url.trim().equals(r.request.url.trim())) return i;
            }
        }
        return null;
    }

    private static int indexOfExample(List<ResponseExample> list, String name) {
        for (int i = 0; i < list.size(); i++) if (EnvironmentMerge.key(list.get(i).name).equals(EnvironmentMerge.key(name))) return i;
        return -1;
    }

    private static boolean definesAuth(Auth auth, boolean root) {
        if (auth == null || auth.type == AuthType.INHERIT) return false;
        return !(root && auth.type == AuthType.NONE);
    }

    private void renewTakenIds(Item item) {
        if (!usedIds.add(item.id)) {
            item.id = Ids.newId();
            usedIds.add(item.id);
        }
        if (item instanceof Folder f) for (Item child : f.items) renewTakenIds(child);
    }

    private static int countRequests(Item item) {
        if (item instanceof Folder f) return f.items.stream().mapToInt(CollectionMerge::countRequests).sum();
        return 1;
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }
}
