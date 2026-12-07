package io.postfx.io;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Three-way merge of JSON documents, used when several PostFX instances share one workspace file:
 * {@code base} is the file as this instance last read or wrote it, {@code mine} the workspace in
 * memory and {@code theirs} the file as another instance wrote it since.
 * <ul>
 *   <li>A value changed on one side only takes that change; when both changed it, mine wins.</li>
 *   <li>Objects merge field by field, so two instances editing different requests, or different
 *       fields of one request, both keep their changes.</li>
 *   <li>Arrays of objects with an {@code id} (collections, folders, requests, environments, examples),
 *       with a unique {@code key} (variables) or the history merge element by element: additions on
 *       both sides are kept, an element removed on one side is removed unless the other side changed it.</li>
 *   <li>Other arrays (headers, checks…) are one value.</li>
 * </ul>
 */
public final class JsonMerge {
    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

    private int conflicts;

    private JsonMerge() {}

    public record Result(JsonNode merged, int conflicts) {}

    public static Result merge(JsonNode base, JsonNode mine, JsonNode theirs) {
        JsonMerge m = new JsonMerge();
        JsonNode merged = m.value(base, mine, theirs, "");
        return new Result(merged, m.conflicts);
    }

    /** Merged value; null means "absent". */
    private JsonNode value(JsonNode base, JsonNode mine, JsonNode theirs, String field) {
        if (same(mine, theirs)) return mine;
        if (same(base, mine)) return theirs;
        if (same(base, theirs)) return mine;
        // changed on both sides
        if (mine != null && theirs != null) {
            if (mine.isObject() && theirs.isObject()) {
                return object(base != null && base.isObject() ? base : null, (ObjectNode) mine, (ObjectNode) theirs);
            }
            if (mine.isArray() && theirs.isArray()) {
                ArrayNode merged = array(base != null && base.isArray() ? (ArrayNode) base : NODES.arrayNode(), (ArrayNode) mine, (ArrayNode) theirs, field);
                if (merged != null) return merged;
            }
        }
        conflicts++;
        // deleted here but changed there: keep the changed one rather than lose it
        return mine != null ? mine : theirs;
    }

    private ObjectNode object(JsonNode base, ObjectNode mine, ObjectNode theirs) {
        ObjectNode out = NODES.objectNode();
        Set<String> names = new LinkedHashSet<>();
        mine.fieldNames().forEachRemaining(names::add);
        theirs.fieldNames().forEachRemaining(names::add);
        for (String name : names) {
            JsonNode v = value(base == null ? null : base.get(name), mine.get(name), theirs.get(name), name);
            if (v != null) out.set(name, v);
        }
        return out;
    }

    /** Element-wise merge, or null when the elements have no identity (the array is then one value). */
    private ArrayNode array(ArrayNode base, ArrayNode mine, ArrayNode theirs, String field) {
        Map<String, JsonNode> b = index(base, field), m = index(mine, field), t = index(theirs, field);
        if (b == null || m == null || t == null) return null;
        List<String> order = new ArrayList<>();
        Map<String, JsonNode> result = new LinkedHashMap<>();
        for (Map.Entry<String, JsonNode> e : m.entrySet()) {
            String id = e.getKey();
            JsonNode v;
            if (t.containsKey(id)) v = value(b.get(id), e.getValue(), t.get(id), "");
            else if (b.containsKey(id)) v = same(b.get(id), e.getValue()) ? null : e.getValue(); // removed there
            else v = e.getValue(); // added here
            if (v != null) {
                order.add(id);
                result.put(id, v);
            }
        }
        // elements only in theirs: added there, or removed here
        String previous = null;
        for (Map.Entry<String, JsonNode> e : t.entrySet()) {
            String id = e.getKey();
            if (!m.containsKey(id)) {
                boolean removedHere = b.containsKey(id);
                if (!removedHere || !same(b.get(id), e.getValue())) {
                    int at = previous == null ? 0 : order.indexOf(previous) + 1;
                    order.add(at, id);
                    result.put(id, e.getValue());
                    if (removedHere) conflicts++;
                }
            }
            if (result.containsKey(id)) previous = id;
        }
        ArrayNode out = NODES.arrayNode();
        for (String id : order) out.add(result.get(id));
        return out;
    }

    /** Elements by identity, in order; null when an element has none or two share one. */
    private static Map<String, JsonNode> index(ArrayNode array, String field) {
        Map<String, JsonNode> out = new LinkedHashMap<>();
        String kind = null;
        Set<String> seen = new HashSet<>();
        for (JsonNode n : array) {
            if (!n.isObject()) return null;
            String id;
            String k;
            if ("history".equals(field) && n.has("timestamp")) {
                k = "history";
                id = n.get("timestamp").asText() + "|" + n.path("name").asText();
            } else if (n.hasNonNull("id") && n.get("id").isTextual()) {
                k = "id";
                id = n.get("id").asText();
            } else if (n.hasNonNull("key") && n.get("key").isTextual()) {
                k = "key";
                id = n.get("key").asText();
            } else {
                return null;
            }
            if (kind == null) kind = k;
            else if (!kind.equals(k)) return null;
            if (!seen.add(id)) return null;
            out.put(id, n);
        }
        return out;
    }

    private static boolean same(JsonNode a, JsonNode b) {
        return a == null ? b == null : a.equals(b);
    }
}
