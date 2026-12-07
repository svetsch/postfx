package io.postfx.io;

import io.postfx.model.Environment;
import io.postfx.model.KeyValue;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

/**
 * Merges imported environments into the ones of the workspace instead of adding copies.
 * An imported environment matches an existing one with the same id (a PostFX file exported
 * from this workspace) or the same name, ignoring case. Its variables are then merged:
 * new names are added, existing ones take the imported value, and variables that are only
 * in the workspace are kept. An empty imported value never replaces a value already set,
 * since exports often leave secrets empty.
 */
public final class EnvironmentMerge {

    /** What happened to one imported environment that matched an existing one. */
    public record Merged(Environment target, int added, int updated) {
        @Override
        public String toString() {
            List<String> parts = new ArrayList<>();
            if (added > 0) parts.add(added + " new");
            if (updated > 0) parts.add(updated + " updated");
            return target.name + " (" + (parts.isEmpty() ? "no change" : String.join(", ", parts)) + ")";
        }
    }

    private EnvironmentMerge() {}

    /**
     * Merges every environment of {@code incoming} that matches one of {@code existing} and
     * removes it from {@code incoming}: what is left there are new environments to add.
     */
    public static List<Merged> merge(List<Environment> existing, List<Environment> incoming) {
        List<Merged> merged = new ArrayList<>();
        for (Iterator<Environment> it = incoming.iterator(); it.hasNext(); ) {
            Environment in = it.next();
            Environment target = find(existing, in);
            if (target == null) continue;
            merged.add(mergeValues(target, in));
            it.remove();
        }
        return merged;
    }

    static Environment find(List<Environment> existing, Environment in) {
        for (Environment e : existing) if (e.id != null && e.id.equals(in.id)) return e;
        String name = key(in.name);
        if (name.isEmpty()) return null;
        for (Environment e : existing) if (key(e.name).equals(name)) return e;
        return null;
    }

    static Merged mergeValues(Environment target, Environment in) {
        int[] n = mergeKeyValues(target.values, in.values);
        return new Merged(target, n[0], n[1]);
    }

    /**
     * Merges {@code in} into {@code target} by key: new keys are added, existing ones take the
     * imported value (unless it is empty), type and description; keys only in {@code target} stay.
     *
     * @return the number of added and of updated rows
     */
    public static int[] mergeKeyValues(List<KeyValue> target, List<KeyValue> in) {
        int added = 0, updated = 0;
        for (KeyValue v : in) {
            if (v.key == null || v.key.isBlank()) continue;
            KeyValue old = target.stream().filter(x -> v.key.equals(x.key)).findFirst().orElse(null);
            if (old == null) {
                target.add(copy(v));
                added++;
                continue;
            }
            boolean changed = false;
            String value = v.value == null ? "" : v.value;
            if (!value.isEmpty() && !value.equals(old.value)) {
                old.value = value;
                changed = true;
            }
            if (v.type != null && !v.type.equals(old.type)) {
                old.type = v.type;
                changed = true;
            }
            if (v.description != null && !v.description.isBlank() && !v.description.equals(old.description)) {
                old.description = v.description;
                changed = true;
            }
            if (changed) updated++;
        }
        return new int[] {added, updated};
    }

    private static KeyValue copy(KeyValue v) {
        KeyValue c = new KeyValue(v.key, v.value == null ? "" : v.value, v.enabled);
        c.type = v.type;
        c.description = v.description;
        return c;
    }

    static String key(String name) {
        return name == null ? "" : name.trim().toLowerCase(Locale.ROOT);
    }
}
