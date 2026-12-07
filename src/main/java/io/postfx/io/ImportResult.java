package io.postfx.io;

import io.postfx.model.Collection;
import io.postfx.model.Environment;
import io.postfx.model.KeyValue;

import java.util.ArrayList;
import java.util.List;

public class ImportResult {
    public String format = "";
    public final List<Collection> collections = new ArrayList<>();
    public final List<Environment> environments = new ArrayList<>();
    public final List<KeyValue> globals = new ArrayList<>();
    public final List<String> warnings = new ArrayList<>();
    /** Imported environments merged into existing ones with the same name (no longer in {@link #environments}). */
    public final List<EnvironmentMerge.Merged> mergedEnvironments = new ArrayList<>();
    /** Imported collections merged into existing ones with the same name (no longer in {@link #collections}). */
    public final List<CollectionMerge.Merged> mergedCollections = new ArrayList<>();

    public String summary() {
        StringBuilder sb = new StringBuilder(format);
        if (!collections.isEmpty()) sb.append(": ").append(collections.size()).append(" collection(s)");
        if (!environments.isEmpty()) sb.append(", ").append(environments.size()).append(" environment(s)");
        if (!mergedCollections.isEmpty()) {
            sb.append(", merged into ").append(mergedCollections.size() == 1 ? "collection " : "collections ");
            sb.append(String.join(", ", mergedCollections.stream().map(Object::toString).toList()));
        }
        if (!mergedEnvironments.isEmpty()) {
            sb.append(", merged into ").append(mergedEnvironments.size() == 1 ? "environment " : "environments ");
            sb.append(String.join(", ", mergedEnvironments.stream().map(Object::toString).toList()));
        }
        if (!globals.isEmpty()) sb.append(", ").append(globals.size()).append(" global variable(s)");
        return sb.toString();
    }
}
