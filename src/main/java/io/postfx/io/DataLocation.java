package io.postfx.io;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/**
 * Where PostFX keeps its data (workspace.json and its backup). Several PostFX instances, on one
 * computer or on several through a shared folder, can use the same data folder. The first of
 * these wins:
 * <ol>
 *   <li>the {@code --data-dir <folder>} option of the application (system property {@code postfx.home},
 *       which the option sets);</li>
 *   <li>the {@code POSTFX_HOME} environment variable;</li>
 *   <li>the folder chosen in Settings, kept in {@code ~/.postfx/postfx.properties} ({@code dataDir=});</li>
 *   <li>{@code ~/.postfx}.</li>
 * </ol>
 */
public final class DataLocation {
    public static final String PROPERTY = "postfx.home";
    public static final String ENV = "POSTFX_HOME";
    public static final String OPTION = "--data-dir";
    static final String KEY = "dataDir";

    /** Where the folder setting comes from. */
    public enum Source {
        OPTION("the --data-dir option"), ENVIRONMENT("the POSTFX_HOME environment variable"),
        SETTINGS("Settings"), DEFAULT("the default location");

        public final String label;

        Source(String label) {
            this.label = label;
        }
    }

    public record Resolved(Path folder, Source source) {}

    private DataLocation() {}

    /** The default folder, also the home of the properties file: ~/.postfx. */
    public static Path defaultFolder() {
        return Path.of(System.getProperty("user.home"), ".postfx");
    }

    public static Path propertiesFile() {
        return defaultFolder().resolve("postfx.properties");
    }

    public static Resolved resolve() {
        return resolve(System.getProperty(PROPERTY), System.getenv(ENV), propertiesFile(), defaultFolder());
    }

    static Resolved resolve(String property, String env, Path properties, Path fallback) {
        if (!blank(property)) return new Resolved(Path.of(property.trim()).toAbsolutePath().normalize(), Source.OPTION);
        if (!blank(env)) return new Resolved(Path.of(env.trim()).toAbsolutePath().normalize(), Source.ENVIRONMENT);
        String configured = readConfigured(properties);
        if (!blank(configured)) return new Resolved(Path.of(configured.trim()).toAbsolutePath().normalize(), Source.SETTINGS);
        return new Resolved(fallback, Source.DEFAULT);
    }

    /** The folder chosen in Settings, or null. */
    public static String readConfigured(Path properties) {
        if (!Files.exists(properties)) return null;
        Properties p = new Properties();
        try (Reader r = Files.newBufferedReader(properties, StandardCharsets.UTF_8)) {
            p.load(r);
        } catch (IOException e) {
            return null;
        }
        return p.getProperty(KEY);
    }

    /** Remembers the folder chosen in Settings (null: back to the default folder). */
    public static void writeConfigured(Path properties, Path folder) throws IOException {
        Properties p = new Properties();
        if (Files.exists(properties)) {
            try (Reader r = Files.newBufferedReader(properties, StandardCharsets.UTF_8)) {
                p.load(r);
            }
        }
        if (folder == null) p.remove(KEY);
        else p.setProperty(KEY, folder.toAbsolutePath().normalize().toString());
        Files.createDirectories(properties.getParent());
        try (Writer w = Files.newBufferedWriter(properties, StandardCharsets.UTF_8)) {
            p.store(w, "PostFX: data folder chosen in Settings");
        }
    }

    /**
     * Removes {@code --data-dir <folder>} (or {@code --data-dir=<folder>}) from the arguments and
     * sets the {@link #PROPERTY} system property; returns the other arguments.
     */
    public static String[] applyOption(String[] args) {
        java.util.List<String> rest = new java.util.ArrayList<>();
        for (int i = 0; i < args.length; i++) {
            String a = args[i];
            if (a.equals(OPTION) && i + 1 < args.length) {
                System.setProperty(PROPERTY, args[++i]);
            } else if (a.startsWith(OPTION + "=")) {
                System.setProperty(PROPERTY, a.substring(OPTION.length() + 1));
            } else {
                rest.add(a);
            }
        }
        return rest.toArray(String[]::new);
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }
}
