package io.postfx.ui;

import io.postfx.engine.HttpResult;
import io.postfx.engine.JsonUtil;
import io.postfx.model.KeyValue;
import io.postfx.model.ResponseExample;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.List;

/**
 * The saved responses of a request (Postman "examples"): a list on the left, the selected example on the right
 * (name, status, content type and body, all editable).
 */
public class ExamplesEditor extends BorderPane {
    static final List<String> CONTENT_TYPES = List.of("application/json", "application/xml", "text/plain", "text/html", "text/csv");

    private final ListView<ResponseExample> list = new ListView<>();
    private final TextField name = new TextField();
    private final TextField status = new TextField();
    private final TextField statusText = new TextField();
    private final ComboBox<String> contentType = new ComboBox<>();
    private final CodeEditor body = new CodeEditor("json");
    private final Label empty = new Label("No example yet. Send the request and click \"Save as example\" above the response, or add one by hand.");
    private final StackPane detail = new StackPane();
    private List<ResponseExample> examples = new ArrayList<>();
    private Runnable onChange = () -> {};
    private boolean loading;

    public ExamplesEditor() {
        Label hint = new Label("Saved responses of this request: they document what the API answers, appear in test documents "
                + "and are exported to Postman (examples) and PostFX files.");
        hint.getStyleClass().add("hint");
        hint.setWrapText(true);
        Button add = new Button("+ Add example");
        add.setOnAction(e -> {
            ResponseExample x = new ResponseExample("New example", 200, "OK", "{\n  \n}");
            x.headers.add(new KeyValue("Content-Type", "application/json"));
            addExample(x);
        });
        Button remove = new Button("Delete");
        remove.setTooltip(new Tooltip("Delete the selected example"));
        remove.disableProperty().bind(list.getSelectionModel().selectedItemProperty().isNull());
        remove.setOnAction(e -> {
            ResponseExample x = list.getSelectionModel().getSelectedItem();
            if (x == null) return;
            examples.remove(x);
            refreshList(null);
            onChange.run();
        });
        Button beautify = new Button("Beautify");
        beautify.setTooltip(new Tooltip("Indent the JSON or XML body"));
        beautify.setOnAction(e -> body.setText(io.postfx.engine.XmlUtil.prettyBody(body.getText(), contentType.getValue())));
        Region grow = new Region();
        HBox.setHgrow(grow, Priority.ALWAYS);
        HBox bar = new HBox(8, add, remove, grow, beautify);
        bar.setAlignment(Pos.CENTER_LEFT);
        VBox top = new VBox(6, hint, bar);
        top.setPadding(new Insets(6));
        setTop(top);

        list.setCellFactory(v -> new ListCell<>() {
            @Override
            protected void updateItem(ResponseExample x, boolean isEmpty) {
                super.updateItem(x, isEmpty);
                if (isEmpty || x == null) {
                    setText(null);
                    return;
                }
                String n = x.name == null || x.name.isBlank() ? x.statusLine() : x.name;
                setText(n + (n.equals(x.statusLine()) ? "" : "   " + x.status));
            }
        });
        list.getSelectionModel().selectedItemProperty().addListener((o, a, b) -> show(b));

        name.setPromptText("Name, e.g. Order created");
        status.setPrefColumnCount(4);
        status.setPromptText("200");
        statusText.setPromptText("OK");
        contentType.setEditable(true);
        contentType.getItems().setAll(CONTENT_TYPES);
        contentType.setMaxWidth(Double.MAX_VALUE);
        GridPane form = new GridPane();
        form.setHgap(8);
        form.setVgap(6);
        form.addRow(0, new Label("Name"), name);
        HBox statusBox = new HBox(6, status, statusText);
        HBox.setHgrow(statusText, Priority.ALWAYS);
        form.addRow(1, new Label("Status"), statusBox);
        form.addRow(2, new Label("Content-Type"), contentType);
        GridPane.setHgrow(name, Priority.ALWAYS);
        GridPane.setHgrow(statusBox, Priority.ALWAYS);
        GridPane.setHgrow(contentType, Priority.ALWAYS);
        BorderPane editor = new BorderPane(body);
        editor.setTop(form);
        BorderPane.setMargin(form, new Insets(0, 0, 6, 0));
        empty.getStyleClass().add("hint");
        empty.setWrapText(true);
        detail.getChildren().addAll(empty, editor);
        detail.setPadding(new Insets(0, 6, 6, 6));
        editor.visibleProperty().bind(list.getSelectionModel().selectedItemProperty().isNotNull());
        empty.visibleProperty().bind(editor.visibleProperty().not());

        SplitPane split = new SplitPane(list, detail);
        split.setDividerPositions(0.25);
        SplitPane.setResizableWithParent(list, false);
        setCenter(split);

        name.textProperty().addListener((o, a, b) -> edit(x -> x.name = b));
        status.textProperty().addListener((o, a, b) -> edit(x -> {
            try {
                int code = Integer.parseInt(b.strip());
                // the reason phrase follows the code unless it was written by hand
                boolean standard = x.statusText == null || x.statusText.isBlank() || x.statusText.equals(HttpResult.reasonPhrase(x.status));
                x.status = code;
                if (standard) statusText.setText(HttpResult.reasonPhrase(code));
            } catch (NumberFormatException ignored) {
                // keep the last valid code while typing
            }
        }));
        statusText.textProperty().addListener((o, a, b) -> edit(x -> x.statusText = b));
        contentType.valueProperty().addListener((o, a, b) -> edit(x -> {
            x.headers.removeIf(h -> h.key != null && h.key.equalsIgnoreCase("Content-Type"));
            if (b != null && !b.isBlank()) x.headers.add(0, new KeyValue("Content-Type", b.strip()));
            body.setLanguage(language(b));
        }));
        body.onChange(t -> edit(x -> x.body = t));
    }

    public void setOnChange(Runnable r) {
        this.onChange = r;
    }

    public void setExamples(List<ResponseExample> list) {
        this.examples = list;
        refreshList(list.isEmpty() ? null : list.get(0));
    }

    /** Adds an example (e.g. from "Save as example") and selects it. */
    public void addExample(ResponseExample x) {
        examples.add(x);
        refreshList(x);
        onChange.run();
    }

    /** Asks the name of an example saved from a response ("200 OK" by default); empty when cancelled. */
    static java.util.Optional<String> askName(io.postfx.model.RequestItem item, HttpResult res) {
        String suggested = res.status + " " + (res.statusText == null ? "" : res.statusText).strip();
        javafx.scene.control.TextInputDialog d = Dialogs.own(new javafx.scene.control.TextInputDialog(suggested.strip()));
        d.setTitle("Save as example");
        d.setHeaderText("Keep this response with “" + item.name + "” (Examples tab)");
        d.setContentText("Example name:");
        return d.showAndWait().map(n -> n.isBlank() ? suggested.strip() : n.strip());
    }

    /**
     * Saves a response as an example of a request from outside its editor (Runner, collection tree):
     * the open editor of the request shows it at once, otherwise it is added to the request.
     */
    public static void saveResponse(AppContext ctx, io.postfx.model.RequestItem item, HttpResult res) {
        if (res == null || res.failed()) return;
        java.util.Optional<String> name = askName(item, res);
        if (name.isEmpty()) return;
        ResponseExample x = fromResponse(name.get(), res);
        RequestEditor open = ctx.main() == null ? null : ctx.main().editorOf(item);
        if (open != null) open.addExample(x);
        else {
            item.examples.add(x);
            ctx.fireTreeChanged();
        }
        ctx.status.set("Response saved as example “" + x.name + "” of " + item.name);
    }

    /** An example from a received response. */
    public static ResponseExample fromResponse(String name, HttpResult res) {
        ResponseExample x = new ResponseExample(name, res.status, res.statusText, res.body);
        for (KeyValue h : res.headers) {
            String k = h.key == null ? "" : h.key.toLowerCase();
            // the headers that describe the body; dates, cookies and connection details are not part of an example
            if (k.equals("content-type") || k.equals("location") || k.startsWith("x-") && !k.contains("request-id") && !k.contains("trace")) {
                x.headers.add(new KeyValue(h.key, h.value));
            }
        }
        String ct = x.contentType();
        if (ct.contains("json")) x.body = JsonUtil.prettyOrSame(res.body);
        return x;
    }

    private void refreshList(ResponseExample select) {
        list.getItems().setAll(examples);
        if (select != null) list.getSelectionModel().select(select);
        else if (!examples.isEmpty()) list.getSelectionModel().selectFirst();
        else show(null);
    }

    private void show(ResponseExample x) {
        loading = true;
        try {
            if (x == null) return;
            name.setText(x.name);
            status.setText(String.valueOf(x.status));
            statusText.setText(x.statusText);
            String ct = x.contentType();
            contentType.setValue(ct.isEmpty() ? null : ct);
            body.setLanguage(language(ct));
            body.setText(x.body == null ? "" : x.body);
        } finally {
            loading = false;
        }
    }

    private void edit(java.util.function.Consumer<ResponseExample> change) {
        ResponseExample x = list.getSelectionModel().getSelectedItem();
        if (loading || x == null) return;
        change.accept(x);
        list.refresh();
        onChange.run();
    }

    private static String language(String contentType) {
        String ct = contentType == null ? "" : contentType.toLowerCase();
        return ct.contains("json") ? "json" : ct.contains("xml") || ct.contains("html") ? "xml" : "text";
    }
}
