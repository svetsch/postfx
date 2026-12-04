package io.postfx.ui;

import io.postfx.engine.ExtractorEvaluator;
import io.postfx.engine.HttpResult;
import io.postfx.engine.VariableContext;
import io.postfx.model.ExtractSource;
import io.postfx.model.Extractor;
import io.postfx.model.VarScope;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.OverrunStyle;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Extractors: copy response values into variables so the next requests of a chain can use them.
 * Each extractor is also evaluated on the last response of the request (dry run, nothing is stored), so a path or a
 * regex can be tried without sending the request again.
 */
public class ExtractorsEditor extends BorderPane {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault());

    private final VBox rows = new VBox(6);
    private final Label responseInfo = new Label();
    private final Button test = new Button("▶ Test on last response");
    private final Map<Extractor, Label> results = new IdentityHashMap<>();
    private List<Extractor> extractors = new ArrayList<>();
    private Runnable onChange = () -> {};
    private Supplier<HttpResult> lastResponse = () -> null;
    private Supplier<VariableContext> variables = VariableContext::new;
    private long responseTime;

    public ExtractorsEditor() {
        Label hint = new Label("After the response, each extractor stores a value in a variable (use it later as {{name}}). "
                + "This is how request chains are built: e.g. extract $.token from a login and use {{token}} in the next requests.");
        hint.getStyleClass().add("hint");
        hint.setWrapText(true);
        Button add = new Button("+ Add extractor");
        add.setOnAction(e -> addExtractor(new Extractor()));
        test.setTooltip(new Tooltip("Evaluate the extractors on the last response of this request (Send or Runner). "
                + "Nothing is stored: variables are only set when the request is sent."));
        test.setOnAction(e -> refreshResults());
        responseInfo.getStyleClass().add("hint");
        Button help = new Button("? Help");
        help.getStyleClass().add("link-button");
        help.setOnAction(e -> HelpWindow.show(getScene().getWindow(), "Extractors"));
        Region grow = new Region();
        HBox.setHgrow(grow, Priority.ALWAYS);
        HBox bar = new HBox(8, add, test, responseInfo, grow, help);
        bar.setAlignment(Pos.CENTER_LEFT);
        VBox top = new VBox(6, hint, bar);
        top.setPadding(new Insets(6));
        setTop(top);
        ScrollPane sp = new ScrollPane(rows);
        sp.setFitToWidth(true);
        rows.setPadding(new Insets(4, 6, 4, 6));
        setCenter(sp);
        refreshResults();
    }

    public void setOnChange(Runnable r) {
        this.onChange = r;
    }

    /** Where the last response of the request and the variables (to resolve {{vars}} in expressions) come from. */
    public void setResponseSource(Supplier<HttpResult> lastResponse, Supplier<VariableContext> variables) {
        this.lastResponse = lastResponse;
        this.variables = variables;
        refreshResults();
    }

    /** Call after a new response: evaluates every extractor on it. */
    public void responseChanged() {
        responseTime = System.currentTimeMillis();
        refreshResults();
    }

    public void setExtractors(List<Extractor> list) {
        this.extractors = list;
        rows.getChildren().clear();
        results.clear();
        for (Extractor e : list) rows.getChildren().add(row(e));
        refreshResults();
    }

    public void addExtractor(Extractor e) {
        extractors.add(e);
        rows.getChildren().add(row(e));
        refreshResults();
        onChange.run();
    }

    /** Evaluates all extractors on the last response and shows the values they would store. */
    public void refreshResults() {
        HttpResult res = lastResponse.get();
        test.setDisable(res == null);
        responseInfo.setText(res == null ? "Send the request once to test the extractors on its response"
                : "Last response: " + res.status + " " + res.statusText + (responseTime > 0 ? " at " + TIME.format(Instant.ofEpochMilli(responseTime)) : ""));
        VariableContext vars = res == null ? null : variables.get();
        results.forEach((ex, label) -> showResult(ex, label, res, vars));
    }

    private void refreshResult(Extractor ex) {
        Label label = results.get(ex);
        HttpResult res = lastResponse.get();
        if (label != null) showResult(ex, label, res, res == null ? null : variables.get());
    }

    private static void showResult(Extractor ex, Label label, HttpResult res, VariableContext vars) {
        label.getStyleClass().removeAll("pass", "fail");
        if (res == null) {
            label.setText("");
            label.setTooltip(null);
            label.setVisible(false);
            label.setManaged(false);
            return;
        }
        label.setVisible(true);
        label.setManaged(true);
        ExtractorEvaluator.Preview p = ExtractorEvaluator.test(ex, res, vars);
        String name = ex.variable == null || ex.variable.isBlank() ? "(no variable name)" : ex.variable;
        if (p.found()) {
            String v = p.value().replace("\r", "").replace("\n", "⏎");
            label.setText("✔ " + name + " = " + (v.length() > 300 ? v.substring(0, 300) + "…" : v));
            label.setTooltip(new Tooltip(p.value().length() > 4000 ? p.value().substring(0, 4000) + "…" : p.value()));
            label.getStyleClass().add("pass");
        } else {
            label.setText("✘ " + p.error());
            label.setTooltip(null);
            label.getStyleClass().add("fail");
        }
    }

    private VBox row(Extractor ex) {
        CheckBox enabled = new CheckBox();
        enabled.setSelected(ex.enabled);
        TextField variable = new TextField(ex.variable);
        variable.setPromptText("variable name");
        variable.setPrefWidth(140);
        ComboBox<ExtractSource> source = new ComboBox<>();
        source.getItems().addAll(ExtractSource.values());
        source.setValue(ex.source);
        TextField expression = new TextField(ex.expression);
        HBox.setHgrow(expression, Priority.ALWAYS);
        expression.setMaxWidth(Double.MAX_VALUE);
        Label into = new Label("into");
        ComboBox<VarScope> scope = new ComboBox<>();
        scope.getItems().addAll(VarScope.values());
        scope.setValue(ex.scope);
        scope.setTooltip(new Tooltip("Variable scope where the value is stored"));
        Button del = new Button("✕");
        del.getStyleClass().add("icon-button");
        Label result = new Label();
        result.getStyleClass().addAll("label", "extract-result");
        result.setTextOverrun(OverrunStyle.ELLIPSIS);
        result.setMaxWidth(Double.MAX_VALUE);
        result.setPadding(new Insets(0, 0, 0, 28));
        results.put(ex, result);

        Runnable refresh = () -> {
            boolean needs = ex.source != ExtractSource.STATUS && ex.source != ExtractSource.BODY;
            expression.setDisable(!needs);
            expression.setPromptText(switch (ex.source) {
                case JSON_PATH -> "$.data.token";
                case HEADER -> "header name, e.g. Location";
                case BODY_REGEX -> "regex, e.g. id=(\\d+)";
                default -> "";
            });
        };
        refresh.run();
        enabled.selectedProperty().addListener((o, a, b) -> { ex.enabled = b; onChange.run(); });
        variable.textProperty().addListener((o, a, b) -> { ex.variable = b; refreshResult(ex); onChange.run(); });
        source.valueProperty().addListener((o, a, b) -> { ex.source = b; refresh.run(); refreshResult(ex); onChange.run(); });
        expression.textProperty().addListener((o, a, b) -> { ex.expression = b; refreshResult(ex); onChange.run(); });
        scope.valueProperty().addListener((o, a, b) -> { ex.scope = b; onChange.run(); });

        Label from = new Label("=");
        HBox line = new HBox(6, enabled, variable, from, source, expression, into, scope, del);
        line.setAlignment(Pos.CENTER_LEFT);
        VBox row = new VBox(2, line, result);
        del.setOnAction(e -> {
            extractors.remove(ex);
            results.remove(ex);
            rows.getChildren().remove(row);
            onChange.run();
        });
        return row;
    }
}
