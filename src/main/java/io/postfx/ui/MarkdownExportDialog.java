package io.postfx.ui;

import io.postfx.engine.RunReport;
import io.postfx.io.DocumentFormat;
import io.postfx.io.HttpClientCode;
import io.postfx.io.MarkdownExporter;
import io.postfx.model.Collection;
import io.postfx.model.Environment;
import io.postfx.model.Folder;
import io.postfx.model.Item;
import io.postfx.model.RequestItem;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.CheckBoxTreeItem;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
import javafx.scene.control.cell.CheckBoxTreeCell;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.util.Duration;
import javafx.util.StringConverter;

import java.io.File;
import java.nio.file.Files;
import java.util.HashSet;
import java.util.Set;

/**
 * Test document / test report export: the sections and the requests to include, the format (Word, Markdown or plain
 * text), with a live preview.
 */
final class MarkdownExportDialog {
    /** The section choices of the last export, kept for the session. */
    private static final MarkdownExporter.Options LAST = new MarkdownExporter.Options();
    private static DocumentFormat lastFormat = DocumentFormat.WORD;

    private MarkdownExportDialog() {}

    static void show(AppContext ctx, Collection c, Folder scope, RunReport report) {
        show(ctx, c, scope, report, null);
    }

    /** @param preselected ids of the requests ticked at first; null for all of them */
    static void show(AppContext ctx, Collection c, Folder scope, RunReport report, Set<String> preselected) {
        if (c == null) return;
        Folder root = scope == null ? c : scope;
        Dialog<ButtonType> d = Dialogs.own(new Dialog<>());
        d.setTitle(report == null ? "Export test document" : "Export test report");
        d.setHeaderText((report == null ? "Test document for \"" : "Test report for \"") + root.name + "\"");
        d.setResizable(true);

        // ---- options
        ComboBox<Environment> env = new ComboBox<>();
        env.getItems().add(null);
        env.getItems().addAll(ctx.workspace.environments);
        env.setValue(ctx.activeEnvironment.get());
        env.setMaxWidth(Double.MAX_VALUE);
        env.setConverter(new StringConverter<>() {
            @Override
            public String toString(Environment e) {
                return e == null ? "No environment" : e.name;
            }

            @Override
            public Environment fromString(String s) {
                return null;
            }
        });
        CheckBox summary = check("Summary table", LAST.summary);
        CheckBox configuration = check("Configuration (variables, authentication)", LAST.configuration);
        CheckBox descriptions = check("Descriptions", LAST.descriptions);
        CheckBox details = check("Request details (URL, auth, query, headers)", LAST.requestDetails);
        CheckBox bodies = check("Request bodies", LAST.bodies);
        CheckBox scripts = check("Pre-request and test scripts", LAST.includeScripts);
        CheckBox expected = check(report == null ? "Expected results" : "Expected and actual results", LAST.expectedResults);
        CheckBox extracted = check("Values passed to the next test cases", LAST.extractedValues);
        CheckBox checklist = check("Check boxes and result line (manual testing)", report == null && LAST.checklist);
        checklist.setDisable(report != null);
        CheckBox code = check("HTTP client code, variables replaced", LAST.clientCode);
        ComboBox<HttpClientCode.Client> client = new ComboBox<>();
        client.getItems().setAll(HttpClientCode.Client.values());
        client.setValue(HttpClientCode.Client.of(ctx.workspace.settings.codeClient));
        client.setVisibleRowCount(12);
        CheckBox examples = check("Response examples", LAST.responseExamples);
        examples.setTooltip(new javafx.scene.control.Tooltip("The examples saved with each request (Examples tab, \"Save as example\"); "
                + "for a request without one, " + (report == null ? "the last response received (Send or Runner)" : "the response received in this run")));
        CheckBox mask = check("Hide secret values", LAST.maskSecrets);
        mask.setTooltip(new javafx.scene.control.Tooltip("Secret variables, passwords, tokens and API keys in the code, and fields such as "
                + "access_token or password in the responses, are shown as ••••••"));
        client.disableProperty().bind(code.selectedProperty().not());
        VBox codeOptions = new VBox(5, client);
        codeOptions.setPadding(new Insets(0, 0, 0, 26));

        // ---- requests
        CheckBoxTreeItem<Item> rootItem = treeOf(root);
        if (preselected == null) rootItem.setSelected(true);
        else select(rootItem, preselected);
        TreeView<Item> tree = new TreeView<>(rootItem);
        tree.setCellFactory(CheckBoxTreeCell.forTreeView(t -> ((CheckBoxTreeItem<Item>) t).selectedProperty(),
                new StringConverter<>() {
                    @Override
                    public String toString(TreeItem<Item> t) {
                        return t.getValue().name;
                    }

                    @Override
                    public TreeItem<Item> fromString(String s) {
                        return null;
                    }
                }));
        tree.setPrefHeight(220);
        VBox.setVgrow(tree, Priority.ALWAYS);

        VBox sections = new VBox(5, summary, configuration, descriptions, details, bodies, code, codeOptions, scripts, expected, examples,
                extracted, checklist, mask);
        Label envLabel = new Label("Variables from");
        ComboBox<DocumentFormat> format = new ComboBox<>();
        format.getItems().setAll(DocumentFormat.values());
        format.setValue(lastFormat);
        format.setMaxWidth(Double.MAX_VALUE);
        GridPane top = new GridPane();
        top.setHgap(8);
        top.setVgap(6);
        top.addRow(0, new Label("Format"), format);
        top.addRow(1, envLabel, env);
        GridPane.setHgrow(format, Priority.ALWAYS);
        GridPane.setHgrow(env, Priority.ALWAYS);
        Button selectAll = new Button("All");
        selectAll.setOnAction(e -> rootItem.setSelected(true));
        Button selectNone = new Button("None");
        selectNone.setOnAction(e -> {
            rootItem.setIndeterminate(false);
            rootItem.setSelected(true);
            rootItem.setSelected(false);
        });
        selectAll.getStyleClass().add("small");
        selectNone.getStyleClass().add("small");
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        HBox casesBar = new HBox(6, heading("Test cases"), gap, selectAll, selectNone);
        casesBar.setAlignment(Pos.CENTER_LEFT);
        VBox left = new VBox(8, top, heading("Sections"), sections, casesBar, tree);
        left.setPadding(new Insets(0, 10, 0, 0));
        left.setMinWidth(300);

        // ---- preview
        CodeEditor preview = new CodeEditor("markdown");
        preview.setEditable(false);
        preview.setWrap(true);
        Label stats = new Label();
        stats.getStyleClass().add("hint");
        Button copy = new Button("Copy");
        copy.setOnAction(e -> {
            ClipboardContent cc = new ClipboardContent();
            cc.putString(preview.getText());
            Clipboard.getSystemClipboard().setContent(cc);
            ctx.status.set(format.getValue() == DocumentFormat.TEXT ? "Text copied to the clipboard" : "Markdown copied to the clipboard");
        });
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Label previewTitle = heading("Preview");
        HBox previewBar = new HBox(8, previewTitle, spacer, stats, copy);
        previewBar.setAlignment(Pos.CENTER_LEFT);
        previewBar.setPadding(new Insets(0, 0, 6, 0));
        BorderPane right = new BorderPane(preview);
        right.setTop(previewBar);
        right.setPadding(new Insets(0, 0, 0, 10));

        SplitPane split = new SplitPane(left, right);
        split.setDividerPositions(0.34);
        split.setPrefSize(1060, 640);
        SplitPane.setResizableWithParent(left, false);
        d.getDialogPane().setContent(split);
        ButtonType save = new ButtonType("Save…", javafx.scene.control.ButtonBar.ButtonData.OK_DONE);
        d.getDialogPane().getButtonTypes().addAll(save, ButtonType.CANCEL);

        // ---- live generation
        MarkdownExporter.Options[] current = new MarkdownExporter.Options[1];
        Runnable regenerate = () -> {
            MarkdownExporter.Options o = new MarkdownExporter.Options();
            o.environment = env.getValue();
            o.globals = ctx.workspace.globals;
            o.report = report;
            o.summary = summary.isSelected();
            o.configuration = configuration.isSelected();
            o.descriptions = descriptions.isSelected();
            o.requestDetails = details.isSelected();
            o.bodies = bodies.isSelected();
            o.includeScripts = scripts.isSelected();
            o.expectedResults = expected.isSelected();
            o.extractedValues = extracted.isSelected();
            o.checklist = checklist.isSelected();
            o.clientCode = code.isSelected();
            o.client = client.getValue();
            o.maskSecrets = mask.isSelected();
            o.responseExamples = examples.isSelected();
            synchronized (ctx.lastResponses) {
                o.lastResponses = new java.util.HashMap<>(ctx.lastResponses);
            }
            Set<String> ids = new HashSet<>();
            selectedRequests(rootItem, ids);
            int all = io.postfx.model.Items.flatten(root).size();
            o.requestIds = ids.size() == all ? null : ids;
            current[0] = o;
            String md;
            try {
                md = MarkdownExporter.generate(c, scope, o);
            } catch (Exception ex) {
                md = "Preview failed: " + ex.getMessage();
            }
            DocumentFormat f = format.getValue();
            String shown = f == DocumentFormat.TEXT ? io.postfx.io.PlainTextWriter.fromMarkdown(md) : md;
            preview.setLanguage(f == DocumentFormat.TEXT ? "text" : "markdown");
            previewTitle.setText(switch (f) {
                case MARKDOWN -> "Preview";
                case TEXT -> "Preview (plain text)";
                case WORD -> "Preview (Markdown source of the Word document: headings, tables and code are laid out in Word)";
            });
            showPreview(preview, shown);
            stats.setText(ids.size() + " of " + all + " test cases · " + shown.lines().count() + " lines");
            d.getDialogPane().lookupButton(save).setDisable(ids.isEmpty());
        };
        PauseTransition debounce = new PauseTransition(Duration.millis(150));
        debounce.setOnFinished(e -> regenerate.run());
        Runnable later = debounce::playFromStart;
        env.valueProperty().addListener((o, a, b) -> later.run());
        format.valueProperty().addListener((o, a, b) -> later.run());
        client.valueProperty().addListener((o, a, b) -> {
            ctx.workspace.settings.codeClient = b.id;
            ctx.changed();
            later.run();
        });
        for (CheckBox cb : new CheckBox[]{summary, configuration, descriptions, details, bodies, code, mask, scripts, expected, examples, extracted, checklist}) {
            cb.selectedProperty().addListener((o, a, b) -> later.run());
        }
        onAnySelection(rootItem, later);
        regenerate.run();

        if (d.showAndWait().filter(b -> b == save).isEmpty()) return;
        MarkdownExporter.Options o = current[0];
        remember(o, report == null);
        DocumentFormat chosen = format.getValue();
        lastFormat = chosen;
        save(ctx, c, scope, o, chosen, root.name + (report == null ? " - test document" : " - test report"));
    }

    /** Asks for the file (with the extension of the format) and writes the document. */
    private static void save(AppContext ctx, Collection c, Folder scope, MarkdownExporter.Options o, DocumentFormat format, String baseName) {
        FileChooser fc = new FileChooser();
        fc.setTitle("Save the " + format.label + " document");
        fc.setInitialFileName((baseName + "." + format.extension).replaceAll("[\\\\/:*?\"<>|]", "_"));
        fc.getExtensionFilters().add(new FileChooser.ExtensionFilter(format.toString(), "*." + format.extension));
        File f = fc.showSaveDialog(Dialogs.owner);
        if (f == null) return;
        if (!f.getName().toLowerCase().endsWith("." + format.extension)) f = new File(f.getPath() + "." + format.extension);
        try {
            String md = MarkdownExporter.generate(c, scope, o);
            Files.write(f.toPath(), format.render(md, baseName));
            ctx.status.set(format.label + " document written to " + f);
            javafx.scene.control.Alert done = Dialogs.own(new javafx.scene.control.Alert(javafx.scene.control.Alert.AlertType.INFORMATION));
            done.setTitle("Test document exported");
            done.setHeaderText(format.label + " document written");
            done.setContentText(f.toString());
            ButtonType open = new ButtonType("Open", javafx.scene.control.ButtonBar.ButtonData.OTHER);
            done.getButtonTypes().setAll(open, ButtonType.CLOSE);
            File written = f;
            if (done.showAndWait().filter(b -> b == open).isPresent()) ctx.openBrowser(written.toURI().toString());
        } catch (Exception e) {
            Dialogs.error("Export failed", e.getMessage());
        }
    }

    private static void remember(MarkdownExporter.Options o, boolean plan) {
        LAST.summary = o.summary;
        LAST.configuration = o.configuration;
        LAST.descriptions = o.descriptions;
        LAST.requestDetails = o.requestDetails;
        LAST.bodies = o.bodies;
        LAST.includeScripts = o.includeScripts;
        LAST.expectedResults = o.expectedResults;
        LAST.extractedValues = o.extractedValues;
        LAST.clientCode = o.clientCode;
        LAST.maskSecrets = o.maskSecrets;
        LAST.responseExamples = o.responseExamples;
        if (plan) LAST.checklist = o.checklist;
    }

    /** Replaces the preview text, keeping the scroll position so that toggling an option does not jump to the top. */
    private static void showPreview(CodeEditor preview, String md) {
        var area = preview.area();
        double y = area.getEstimatedScrollY();
        area.replaceText(md);
        area.moveTo(0);
        Platform.runLater(() -> area.scrollYToPixel(y));
    }

    private static void select(TreeItem<Item> t, Set<String> ids) {
        if (t.getValue() instanceof RequestItem r && ids.contains(r.id)) ((CheckBoxTreeItem<Item>) t).setSelected(true);
        for (TreeItem<Item> child : t.getChildren()) select(child, ids);
    }

    private static CheckBoxTreeItem<Item> treeOf(Folder f) {
        CheckBoxTreeItem<Item> item = new CheckBoxTreeItem<>(f, null, false);
        item.setExpanded(true);
        for (Item child : f.items) {
            if (child instanceof Folder sub) item.getChildren().add(treeOf(sub));
            else if (child instanceof RequestItem) item.getChildren().add(new CheckBoxTreeItem<>(child, null, false));
        }
        return item;
    }

    private static void selectedRequests(TreeItem<Item> t, Set<String> out) {
        if (t.getValue() instanceof RequestItem r && ((CheckBoxTreeItem<Item>) t).isSelected()) out.add(r.id);
        for (TreeItem<Item> child : t.getChildren()) selectedRequests(child, out);
    }

    private static void onAnySelection(TreeItem<Item> t, Runnable action) {
        ((CheckBoxTreeItem<Item>) t).selectedProperty().addListener((o, a, b) -> action.run());
        for (TreeItem<Item> child : t.getChildren()) onAnySelection(child, action);
    }

    private static CheckBox check(String text, boolean selected) {
        CheckBox cb = new CheckBox(text);
        cb.setSelected(selected);
        return cb;
    }

    private static Label heading(String text) {
        Label l = new Label(text);
        l.setStyle("-fx-font-weight: bold;");
        return l;
    }
}
