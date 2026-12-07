package io.postfx.ui;

import javafx.scene.layout.HBox;
import javafx.scene.control.Button;
import io.postfx.engine.JsonUtil;
import io.postfx.engine.RequestPreparer;
import io.postfx.engine.VariableContext;
import io.postfx.io.CurlCodec;
import io.postfx.io.JavaTestExporter;
import io.postfx.io.PostmanExporter;
import io.postfx.model.Collection;
import io.postfx.model.Environment;
import io.postfx.model.Folder;
import io.postfx.model.Item;
import io.postfx.model.RequestItem;
import io.postfx.model.Settings;
import javafx.geometry.Insets;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.RadioButton;
import javafx.scene.control.Spinner;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputDialog;
import javafx.scene.control.ToggleGroup;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.VBox;
import javafx.stage.DirectoryChooser;
import javafx.stage.FileChooser;
import javafx.stage.Window;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Small dialogs used across the application. */
public final class Dialogs {
    static Window owner;

    private Dialogs() {}

    static <T extends Dialog<?>> T own(T d) {
        if (owner != null) d.initOwner(owner);
        AppIcons.apply(d.getDialogPane().getScene().getWindow());
        return d;
    }

    public static Optional<String> text(String title, String label, String initial) {
        TextInputDialog d = own(new TextInputDialog(initial));
        d.setTitle(title);
        d.setHeaderText(null);
        d.setContentText(label);
        return d.showAndWait().map(String::strip).filter(s -> !s.isEmpty());
    }

    public static boolean confirm(String title, String message) {
        Alert a = own(new Alert(Alert.AlertType.CONFIRMATION, message, ButtonType.OK, ButtonType.CANCEL));
        a.setTitle(title);
        a.setHeaderText(null);
        return a.showAndWait().filter(b -> b == ButtonType.OK).isPresent();
    }

    /** Asks a question with the given buttons; returns the index of the button chosen, or -1 when the dialog is closed. */
    public static int choose(String header, String message, String... buttons) {
        List<ButtonType> types = new ArrayList<>();
        for (int i = 0; i < buttons.length; i++) {
            types.add(new ButtonType(buttons[i], i == buttons.length - 1 ? ButtonBar.ButtonData.CANCEL_CLOSE
                    : i == 0 ? ButtonBar.ButtonData.OK_DONE : ButtonBar.ButtonData.OTHER));
        }
        Alert a = own(new Alert(Alert.AlertType.CONFIRMATION, message, types.toArray(ButtonType[]::new)));
        a.setTitle("PostFX");
        a.setHeaderText(header);
        a.getDialogPane().setMinWidth(520);
        return a.showAndWait().map(types::indexOf).orElse(-1);
    }

    /** The data folder, where it comes from, and buttons to choose another one (used at the next start). */
    private static javafx.scene.Node dataFolder(AppContext ctx) {
        io.postfx.io.DataLocation.Resolved where = ctx.store.location();
        Label path = new Label(ctx.store.file().getParent().toString());
        path.setTooltip(new javafx.scene.control.Tooltip("Workspace file: " + ctx.store.file()));
        path.setMaxWidth(420);
        Label source = new Label(where == null ? "" : "From " + where.source().label
                + ". PostFX windows using the same folder, on this computer or through a shared folder, share their collections, environments and history.");
        source.getStyleClass().add("hint");
        source.setWrapText(true);
        source.setMaxWidth(460);
        Button change = new Button("Change…");
        change.setTooltip(new javafx.scene.control.Tooltip("Choose the folder used at the next start"));
        change.setOnAction(e -> chooseDataFolder(ctx, source));
        Button reset = new Button("Default");
        reset.setTooltip(new javafx.scene.control.Tooltip("Use " + io.postfx.io.DataLocation.defaultFolder() + " at the next start"));
        reset.setOnAction(e -> {
            try {
                io.postfx.io.DataLocation.writeConfigured(io.postfx.io.DataLocation.propertiesFile(), null);
                source.setText("PostFX uses " + io.postfx.io.DataLocation.defaultFolder() + " at the next start." + overrideNote(where));
            } catch (Exception ex) {
                error("Could not save the data folder", ex.getMessage());
            }
        });
        HBox buttons = new HBox(8, change, reset);
        HBox top = new HBox(10, path, buttons);
        top.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        return new javafx.scene.layout.VBox(4, top, source);
    }

    private static String overrideNote(io.postfx.io.DataLocation.Resolved where) {
        if (where == null) return "";
        return switch (where.source()) {
            case OPTION -> " The --data-dir option still wins when PostFX is started with it.";
            case ENVIRONMENT -> " The POSTFX_HOME environment variable still wins while it is set.";
            default -> "";
        };
    }

    private static void chooseDataFolder(AppContext ctx, Label source) {
        javafx.stage.DirectoryChooser dc = new javafx.stage.DirectoryChooser();
        dc.setTitle("Data folder");
        if (Files.isDirectory(ctx.store.file().getParent())) dc.setInitialDirectory(ctx.store.file().getParent().toFile());
        File chosen = dc.showDialog(owner);
        if (chosen == null) return;
        Path folder = chosen.toPath().toAbsolutePath().normalize();
        Path workspace = folder.resolve("workspace.json");
        try {
            if (!folder.equals(ctx.store.file().getParent()) && !Files.exists(workspace)) {
                int choice = choose("The folder has no PostFX data yet",
                        "Copy puts your current collections, environments, globals, history and settings in " + folder
                                + ".\n\nStart empty begins with the example collection there.",
                        "Copy my data", "Start empty", "Cancel");
                if (choice < 0 || choice == 2) return;
                if (choice == 0) new io.postfx.io.WorkspaceStore(workspace).save(ctx.workspace);
            }
            io.postfx.io.DataLocation.writeConfigured(io.postfx.io.DataLocation.propertiesFile(), folder);
            source.setText("PostFX uses " + folder + " at the next start." + overrideNote(ctx.store.location()));
        } catch (Exception ex) {
            error("Could not use this folder", ex.getMessage());
        }
    }

    public static void error(String title, String message) {
        Alert a = own(new Alert(Alert.AlertType.ERROR));
        a.setTitle("PostFX");
        a.setHeaderText(title);
        a.setContentText(message);
        a.showAndWait();
    }

    public static void info(String title, String message) {
        Alert a = own(new Alert(Alert.AlertType.INFORMATION));
        a.setTitle("PostFX");
        a.setHeaderText(title);
        a.setContentText(message);
        a.getDialogPane().setMinWidth(480);
        a.showAndWait();
    }

    // ------------------------------------------------------------------ save as

    /** Lets the user pick a collection / folder for an unsaved request. */
    public static boolean saveRequestAs(AppContext ctx, RequestItem item) {
        List<Folder> targets = new ArrayList<>();
        List<String> labels = new ArrayList<>();
        for (Collection c : ctx.workspace.collections) collectFolders(c, "", targets, labels);
        Dialog<ButtonType> d = own(new Dialog<>());
        d.setTitle("Save request");
        TextField name = new TextField(item.name);
        ComboBox<String> where = new ComboBox<>();
        where.getItems().add("➕ New collection…");
        where.getItems().addAll(labels);
        where.getSelectionModel().select(labels.isEmpty() ? 0 : 1);
        GridPane g = grid();
        g.addRow(0, new Label("Request name"), name);
        g.addRow(1, new Label("Save to"), where);
        d.getDialogPane().setContent(g);
        d.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        if (d.showAndWait().filter(b -> b == ButtonType.OK).isEmpty()) return false;
        item.name = name.getText().isBlank() ? "New Request" : name.getText().strip();
        int idx = where.getSelectionModel().getSelectedIndex();
        Folder target;
        if (idx <= 0) {
            Optional<String> n = text("New collection", "Collection name", "My Collection");
            if (n.isEmpty()) return false;
            Collection c = new Collection(n.get());
            ctx.workspace.collections.add(c);
            target = c;
        } else {
            target = targets.get(idx - 1);
        }
        target.items.add(item);
        ctx.fireTreeChanged();
        ctx.saveNow();
        return true;
    }

    private static void collectFolders(Folder f, String prefix, List<Folder> out, List<String> labels) {
        String label = prefix + f.name;
        out.add(f);
        labels.add(label);
        for (Item child : f.items) if (child instanceof Folder sub) collectFolders(sub, label + " / ", out, labels);
    }

    static GridPane grid() {
        GridPane g = new GridPane();
        g.setHgap(10);
        g.setVgap(10);
        g.setPadding(new Insets(10));
        return g;
    }

    // ------------------------------------------------------------------ code generation

    public static void showCode(AppContext ctx, RequestItem item) {
        Collection c = ctx.collectionOf(item);
        List<Folder> chain = ctx.ancestorsOf(item);
        io.postfx.model.Auth auth = RequestPreparer.effectiveAuth(item.request, chain);

        Collection single = new Collection(c == null ? "Request" : c.name);
        if (c != null) {
            single.variables.addAll(c.variables);
            single.auth = c.auth;
        }
        RequestItem copy = JsonUtil.copy(item);
        copy.request = RequestPreparer.withEffectiveAuth(item.request, chain);
        single.items.add(copy);
        JavaTestExporter.Options o = new JavaTestExporter.Options();
        o.environment = ctx.activeEnvironment.get();
        o.globals = ctx.workspace.globals;
        o.className = JavaTestExporter.defaultClassName(item.name);
        String java = JavaTestExporter.generate(single, null, o);
        String postman = JsonUtil.toPrettyJson(PostmanExporter.exportCollection(single).get("item").get(0));

        // ---- HTTP client code, every variable replaced
        ComboBox<io.postfx.io.HttpClientCode.Client> client = new ComboBox<>();
        client.getItems().setAll(io.postfx.io.HttpClientCode.Client.values());
        client.setValue(io.postfx.io.HttpClientCode.Client.of(ctx.workspace.settings.codeClient));
        client.setVisibleRowCount(12);
        ComboBox<Environment> env = environmentChoice(ctx);
        CodeEditor clientCode = new CodeEditor();
        clientCode.setEditable(false);
        Label notes = new Label();
        notes.getStyleClass().add("hint");
        notes.setWrapText(true);
        Runnable regenerate = () -> {
            io.postfx.io.HttpClientCode.Client cl = client.getValue();
            VariableContext vars = VariableContext.of(ctx.workspace, c, env.getValue());
            io.postfx.io.HttpClientCode.Spec spec = io.postfx.io.HttpClientCode.spec(item.request, auth, vars, false);
            clientCode.setLanguage(cl.language);
            clientCode.setText(io.postfx.io.HttpClientCode.generate(cl, spec));
            List<String> lines = new ArrayList<>();
            lines.add("Variables are replaced by their values (" + (env.getValue() == null ? "no environment" : "environment " + env.getValue().name)
                    + ", collection and globals); dynamic variables such as {{$guid}} get a new value each time.");
            if (!spec.unresolved.isEmpty()) {
                lines.add("⚠ No value for: " + String.join(", ", spec.unresolved.stream().map(n -> "{{" + n + "}}").toList()));
            }
            lines.addAll(spec.warnings.stream().map(w -> "⚠ " + w).toList());
            notes.setText(String.join("\n", lines));
        };
        client.valueProperty().addListener((obs, a, b) -> {
            ctx.workspace.settings.codeClient = b.id;
            ctx.changed();
            regenerate.run();
        });
        env.valueProperty().addListener((obs, a, b) -> regenerate.run());
        regenerate.run();
        HBox bar = new HBox(8, new Label("Client"), client, new Label("Values from"), env);
        bar.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        VBox clientBox = new VBox(6, bar, clientCode, notes);
        clientBox.setPadding(new Insets(6, 0, 0, 0));
        VBox.setVgrow(clientCode, javafx.scene.layout.Priority.ALWAYS);

        TabPane tabs = new TabPane();
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        Tab clientTab = new Tab("HTTP client", clientBox);
        clientTab.setUserData(clientCode);
        tabs.getTabs().addAll(clientTab, codeTab("Java (JUnit + REST Assured)", java, "java"),
                codeTab("Postman item JSON", postman, "json"));
        Dialog<ButtonType> d = own(new Dialog<>());
        d.setTitle("Code: " + item.name);
        d.setResizable(true);
        VBox box = new VBox(6, tabs);
        // the code tabs take all the space, also when the dialog is resized
        VBox.setVgrow(tabs, javafx.scene.layout.Priority.ALWAYS);
        tabs.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
        box.setPrefSize(900, 600);
        d.getDialogPane().setContent(box);
        ButtonType copyBtn = new ButtonType("Copy", ButtonBar.ButtonData.LEFT);
        d.getDialogPane().getButtonTypes().addAll(copyBtn, ButtonType.CLOSE);
        d.getDialogPane().lookupButton(copyBtn).addEventFilter(javafx.event.ActionEvent.ACTION, e -> {
            Tab t = tabs.getSelectionModel().getSelectedItem();
            CodeEditor ed = (CodeEditor) (t.getUserData() instanceof CodeEditor ce ? ce : t.getContent());
            ClipboardContent cc = new ClipboardContent();
            cc.putString(ed.getText());
            Clipboard.getSystemClipboard().setContent(cc);
            ctx.status.set("Copied to clipboard");
            e.consume();
        });
        d.showAndWait();
    }

    /** "No environment" and the environments of the workspace, the active one selected. */
    static ComboBox<Environment> environmentChoice(AppContext ctx) {
        ComboBox<Environment> env = new ComboBox<>();
        env.getItems().add(null);
        env.getItems().addAll(ctx.workspace.environments);
        env.setValue(ctx.activeEnvironment.get());
        env.setConverter(new javafx.util.StringConverter<>() {
            @Override
            public String toString(Environment e) {
                return e == null ? "No environment" : e.name;
            }

            @Override
            public Environment fromString(String s) {
                return null;
            }
        });
        return env;
    }

    private static Tab codeTab(String title, String code, String lang) {
        CodeEditor ed = new CodeEditor(lang);
        ed.setText(code);
        ed.setEditable(false);
        return new Tab(title, ed);
    }

    // ------------------------------------------------------------------ export

    public static void exportPostman(AppContext ctx, Collection c) {
        FileChooser fc = jsonChooser("Export Postman collection v2.1", c.name + ".postman_collection.json");
        File f = fc.showSaveDialog(owner);
        if (f == null) return;
        try {
            Files.writeString(f.toPath(), JsonUtil.toPrettyJson(PostmanExporter.exportCollection(c)), StandardCharsets.UTF_8);
            ctx.status.set("Exported " + c.name + " to " + f);
            info("Collection exported", "Saved as Postman collection v2.1:\n" + f
                    + "\n\nDeclarative checks and extractors are converted to test scripts so the collection also works in Postman, "
                    + "and are restored as checks when imported back into PostFX.");
        } catch (Exception e) {
            error("Export failed", e.getMessage());
        }
    }

    /** Native PostFX file: everything of the collection (checks, extractors, auth, scripts), optionally with environments. */
    public static void exportPostFx(AppContext ctx, Collection c) {
        Dialog<ButtonType> d = own(new Dialog<>());
        d.setTitle("Export PostFX collection");
        d.setHeaderText("Export \"" + c.name + "\" as a PostFX collection file");
        VBox envBox = new VBox(4);
        envBox.setPadding(new Insets(0, 0, 0, 12));
        java.util.Map<Environment, CheckBox> envChecks = new java.util.LinkedHashMap<>();
        for (Environment e : ctx.workspace.environments) {
            CheckBox cb = new CheckBox(e.name);
            cb.setSelected(e == ctx.activeEnvironment.get());
            envChecks.put(e, cb);
            envBox.getChildren().add(cb);
        }
        if (envChecks.isEmpty()) envBox.getChildren().add(new Label("No environments"));
        CheckBox tokens = new CheckBox("Remove OAuth 2.0 / OpenID Connect tokens");
        tokens.setSelected(true);
        tokens.setTooltip(new javafx.scene.control.Tooltip("Tokens are personal and expire; the settings to get new ones are kept"));
        CheckBox secrets = new CheckBox("Remove the values of secret variables");
        Label hint = new Label("The file keeps everything PostFX knows about the collection: checks, extractors, folder auth, scripts, "
                + "OAuth 2.0 settings and docs. Import it with File › Import file…, or share it with other PostFX users. "
                + "Use the Postman export for other tools.");
        hint.getStyleClass().add("hint");
        hint.setWrapText(true);
        hint.setMaxWidth(460);
        GridPane g = grid();
        int r = 0;
        Label envTitle = new Label("Environments to include");
        envTitle.setStyle("-fx-font-weight: bold;");
        Label privacy = new Label("Personal data");
        privacy.setStyle("-fx-font-weight: bold;");
        g.add(envTitle, 0, r++, 2, 1);
        g.add(envBox, 0, r++, 2, 1);
        g.add(privacy, 0, r++, 2, 1);
        g.add(tokens, 0, r++, 2, 1);
        g.add(secrets, 0, r++, 2, 1);
        g.add(hint, 0, r, 2, 1);
        d.getDialogPane().setContent(g);
        d.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        ((javafx.scene.control.Button) d.getDialogPane().lookupButton(ButtonType.OK)).setText("Save…");
        if (d.showAndWait().filter(b -> b == ButtonType.OK).isEmpty()) return;

        io.postfx.io.PostFxFormat.Options o = new io.postfx.io.PostFxFormat.Options();
        envChecks.forEach((e, cb) -> {
            if (cb.isSelected()) o.environments.add(e);
        });
        o.removeTokens = tokens.isSelected();
        o.removeSecrets = secrets.isSelected();
        FileChooser fc = new FileChooser();
        fc.setTitle("Export PostFX collection");
        fc.setInitialFileName((c.name + io.postfx.io.PostFxFormat.EXTENSION).replaceAll("[\\\\/:*?\"<>|]", "_"));
        fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("PostFX collection", "*" + io.postfx.io.PostFxFormat.EXTENSION, "*.json"));
        File f = fc.showSaveDialog(owner);
        if (f == null) return;
        try {
            Files.writeString(f.toPath(), io.postfx.io.PostFxFormat.exportText(c, o), StandardCharsets.UTF_8);
            ctx.status.set("Exported " + c.name + " to " + f);
            info("Collection exported", "Saved as PostFX collection" + (o.environments.isEmpty() ? "" : " with " + o.environments.size()
                    + " environment(s)") + ":\n" + f);
        } catch (Exception e) {
            error("Export failed", e.getMessage());
        }
    }

    public static void exportEnvironment(AppContext ctx, Environment env) {
        FileChooser fc = jsonChooser("Export Postman environment", env.name + ".postman_environment.json");
        File f = fc.showSaveDialog(owner);
        if (f == null) return;
        try {
            Files.writeString(f.toPath(), JsonUtil.toPrettyJson(PostmanExporter.exportEnvironment(env)), StandardCharsets.UTF_8);
            ctx.status.set("Exported environment to " + f);
        } catch (Exception e) {
            error("Export failed", e.getMessage());
        }
    }

    public static void exportGlobals(AppContext ctx) {
        FileChooser fc = jsonChooser("Export Postman globals", "globals.postman_globals.json");
        File f = fc.showSaveDialog(owner);
        if (f == null) return;
        try {
            Files.writeString(f.toPath(), JsonUtil.toPrettyJson(PostmanExporter.exportGlobals(ctx.workspace.globals)), StandardCharsets.UTF_8);
        } catch (Exception e) {
            error("Export failed", e.getMessage());
        }
    }

    private static FileChooser jsonChooser(String title, String name) {
        FileChooser fc = new FileChooser();
        fc.setTitle(title);
        fc.setInitialFileName(name.replaceAll("[\\\\/:*?\"<>|]", "_"));
        fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("JSON", "*.json"));
        return fc;
    }

    public static void exportJava(AppContext ctx, Collection c, Folder scope) {
        if (c == null) return;
        Dialog<ButtonType> d = own(new Dialog<>());
        d.setTitle("Export Java tests");
        d.setHeaderText("JUnit 5 + REST Assured test class for \"" + (scope == null ? c.name : scope.name) + "\"");
        TextField pkg = new TextField("com.example.api");
        TextField cls = new TextField(JavaTestExporter.defaultClassName(scope == null ? c.name : scope.name));
        ComboBox<Environment> env = new ComboBox<>();
        env.getItems().add(null);
        env.getItems().addAll(ctx.workspace.environments);
        env.setValue(ctx.activeEnvironment.get());
        env.setConverter(new javafx.util.StringConverter<>() {
            @Override
            public String toString(Environment e) {
                return e == null ? "No environment" : e.name;
            }

            @Override
            public Environment fromString(String s) {
                return null;
            }
        });
        CheckBox translate = new CheckBox("Translate Postman scripts into Java assertions (best effort)");
        translate.setSelected(true);
        CheckBox relaxed = new CheckBox("Accept any HTTPS certificate");
        relaxed.setSelected(!ctx.workspace.settings.verifySsl);
        ToggleGroup mode = new ToggleGroup();
        RadioButton maven = new RadioButton("Maven project (pom.xml + test class, runs with 'mvn test')");
        RadioButton file = new RadioButton("Single .java file");
        maven.setToggleGroup(mode);
        file.setToggleGroup(mode);
        maven.setSelected(true);
        GridPane g = grid();
        int r = 0;
        g.addRow(r++, new Label("Package"), pkg);
        g.addRow(r++, new Label("Class name"), cls);
        g.addRow(r++, new Label("Variables from"), env);
        g.add(translate, 0, r++, 2, 1);
        g.add(relaxed, 0, r++, 2, 1);
        g.add(maven, 0, r++, 2, 1);
        g.add(file, 0, r++, 2, 1);
        Label hint = new Label("Requests become ordered @Test methods sharing a variable map, so chained requests keep working.\n"
                + "Checks and extractors become assertions and vars.put(...). Untranslatable script lines are kept as TODO comments.");
        hint.getStyleClass().add("hint");
        hint.setWrapText(true);
        g.add(hint, 0, r, 2, 1);
        d.getDialogPane().setContent(g);
        d.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        if (d.showAndWait().filter(b -> b == ButtonType.OK).isEmpty()) return;

        JavaTestExporter.Options o = new JavaTestExporter.Options();
        o.packageName = pkg.getText().strip();
        o.className = cls.getText().strip();
        o.environment = env.getValue();
        o.globals = ctx.workspace.globals;
        o.translateScripts = translate.isSelected();
        o.relaxedHttps = relaxed.isSelected();
        try {
            if (maven.isSelected()) {
                DirectoryChooser dc = new DirectoryChooser();
                dc.setTitle("Folder for the Maven project");
                File dir = dc.showDialog(owner);
                if (dir == null) return;
                Path target = dir.toPath();
                if (Files.isDirectory(target) && Files.list(target).findAny().isPresent()) {
                    target = target.resolve(o.className.replaceAll("([a-z])([A-Z])", "$1-$2").toLowerCase());
                }
                Path written = JavaTestExporter.writeMavenProject(target, c, scope, o);
                ctx.status.set("Java tests written to " + written);
                info("Java tests exported", "Project: " + target + "\nTest class: " + written + "\n\nRun them with:\n  cd \"" + target + "\"\n  mvn test");
            } else {
                FileChooser fc = new FileChooser();
                fc.setInitialFileName(o.className + ".java");
                fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("Java", "*.java"));
                File f = fc.showSaveDialog(owner);
                if (f == null) return;
                Files.writeString(f.toPath(), JavaTestExporter.generate(c, scope, o), StandardCharsets.UTF_8);
                ctx.status.set("Java test written to " + f);
                info("Java test exported", f + "\n\nDependencies: io.rest-assured:rest-assured:" + JavaTestExporter.REST_ASSURED_VERSION
                        + " and org.junit.jupiter:junit-jupiter:" + JavaTestExporter.JUNIT_VERSION + " (test scope).");
            }
        } catch (Exception e) {
            error("Export failed", e.getMessage());
        }
    }

    // ------------------------------------------------------------------ Markdown test document

    /** Exports a Markdown test document (test plan), or a test report when {@code report} is given. */
    public static void exportMarkdown(AppContext ctx, Collection c, Folder scope, io.postfx.engine.RunReport report) {
        MarkdownExportDialog.show(ctx, c, scope, report);
    }

    // ------------------------------------------------------------------ import from text / URL

    /** Paste dialog: returns the pasted content (cURL, JSON or YAML) or a URL to fetch. */
    public static Optional<String[]> importText() {
        Dialog<ButtonType> d = own(new Dialog<>());
        d.setTitle("Import from text or link");
        d.setHeaderText("Paste a cURL command, a Postman / Insomnia / HAR JSON, an OpenAPI / Swagger document (JSON or YAML)\n"
                + "or a link to one (e.g. https://petstore3.swagger.io/api/v3/openapi.json).");
        TextArea area = new TextArea();
        area.setPromptText("curl https://api.example.com/users -H 'Accept: application/json'");
        area.getStyleClass().add("mono");
        area.setPrefSize(720, 380);
        d.getDialogPane().setContent(area);
        d.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        d.setResizable(true);
        if (d.showAndWait().filter(b -> b == ButtonType.OK).isEmpty()) return Optional.empty();
        String t = area.getText().strip();
        if (t.isEmpty()) return Optional.empty();
        boolean isUrl = t.matches("(?i)^https?://\\S+$");
        return Optional.of(new String[]{isUrl ? "url" : "text", t});
    }

    // ------------------------------------------------------------------ settings

    public static void settings(AppContext ctx) {
        Settings s = ctx.workspace.settings;
        Dialog<ButtonType> d = own(new Dialog<>());
        d.setTitle("Settings");
        Spinner<Integer> timeout = new Spinner<>(1000, 600000, s.timeoutMs, 1000);
        timeout.setEditable(true);
        Spinner<Integer> scriptTimeout = new Spinner<>(100, 600000, s.scriptTimeoutMs, 1000);
        scriptTimeout.setEditable(true);
        Spinner<Integer> history = new Spinner<>(10, 10000, s.historyLimit, 10);
        history.setEditable(true);
        CheckBox redirects = new CheckBox("Follow redirects automatically");
        redirects.setSelected(s.followRedirects);
        CheckBox ssl = new CheckBox("Verify SSL certificates");
        ssl.setSelected(s.verifySsl);
        CheckBox dark = new CheckBox("Dark theme");
        java.util.Map<String, String> tabChoices = new java.util.LinkedHashMap<>();
        tabChoices.put(Settings.RESPONSE_TAB_BODY, "Response body");
        tabChoices.put(Settings.RESPONSE_TAB_TESTS, "Test results");
        tabChoices.put(Settings.RESPONSE_TAB_CONSOLE, "Console");
        tabChoices.put(Settings.RESPONSE_TAB_HEADERS, "Headers");
        tabChoices.put(Settings.RESPONSE_TAB_AUTO, "Automatic (failed tests or script errors first)");
        tabChoices.put(Settings.RESPONSE_TAB_KEEP, "Keep the last selected tab");
        ComboBox<String> responseTab = new ComboBox<>();
        responseTab.getItems().addAll(tabChoices.keySet());
        responseTab.setConverter(new javafx.util.StringConverter<>() {
            @Override
            public String toString(String key) {
                return key == null ? "" : tabChoices.getOrDefault(key, key);
            }

            @Override
            public String fromString(String s) {
                return s;
            }
        });
        responseTab.setValue(tabChoices.containsKey(s.responseTab) ? s.responseTab : Settings.RESPONSE_TAB_BODY);
        responseTab.setTooltip(new javafx.scene.control.Tooltip("Response tab shown after sending a request"));
        dark.setSelected(ctx.main().isDark());
        GridPane g = grid();
        int r = 0;
        g.addRow(r++, new Label("Request timeout (ms)"), timeout);
        g.addRow(r++, new Label("Script timeout (ms)"), scriptTimeout);
        g.addRow(r++, new Label("History size"), history);
        g.addRow(r++, new Label("After sending, show"), responseTab);
        Label proxy = new Label(s.proxyLabel());
        Button proxies = new Button("Proxies…");
        proxies.setTooltip(new javafx.scene.control.Tooltip("Choose the proxy and manage the proxy configurations"));
        proxies.setOnAction(e -> {
            if (ProxiesDialog.show(ctx)) proxy.setText(s.proxyLabel());
        });
        HBox proxyBox = new HBox(10, proxy, proxies);
        proxyBox.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        g.addRow(r++, new Label("Proxy"), proxyBox);
        g.add(redirects, 0, r++, 2, 1);
        g.add(ssl, 0, r++, 2, 1);
        g.add(dark, 0, r++, 2, 1);
        g.addRow(r++, new Label("Data folder"), dataFolder(ctx));
        d.getDialogPane().setContent(g);
        d.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        if (d.showAndWait().filter(b -> b == ButtonType.OK).isEmpty()) return;
        s.timeoutMs = timeout.getValue();
        s.scriptTimeoutMs = scriptTimeout.getValue();
        s.historyLimit = history.getValue();
        s.followRedirects = redirects.isSelected();
        s.verifySsl = ssl.isSelected();
        s.responseTab = responseTab.getValue();
        ctx.main().setDark(dark.isSelected());
        ctx.changed();
    }
}
