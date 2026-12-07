package io.postfx;

import io.postfx.cli.Cli;

/**
 * Entry point. Without arguments it starts the JavaFX application; with a command ("run", "convert",
 * "export-java") it runs headless. Kept free of JavaFX types so the jar also works from the class path.
 */
public final class Launcher {
    private Launcher() {}

    public static void main(String[] args) {
        if (System.getProperty("polyglot.engine.WarnInterpreterOnly") == null) {
            System.setProperty("polyglot.engine.WarnInterpreterOnly", "false");
        }
        // "System proxy" (the default proxy setting) follows the proxy configured in the operating system
        if (System.getProperty("java.net.useSystemProxies") == null) {
            System.setProperty("java.net.useSystemProxies", "true");
        }
        // "--data-dir <folder>": the data folder, for the application and the command line alike
        args = io.postfx.io.DataLocation.applyOption(args);
        if (args.length > 0) {
            System.exit(Cli.main(args));
        }
        io.postfx.ui.PostFxApp.launchApp(args);
    }
}
