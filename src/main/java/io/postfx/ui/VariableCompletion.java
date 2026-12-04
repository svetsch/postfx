package io.postfx.ui;

import io.postfx.engine.DynamicVariables;
import io.postfx.engine.VariableContext;
import javafx.application.Platform;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.geometry.Rectangle2D;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.skin.TextAreaSkin;
import javafx.scene.control.skin.TextFieldSkin;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.stage.Popup;
import org.fxmisc.richtext.GenericStyledArea;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Completion of {{variables}} in every text field, table cell, body and script editor of a window: typing
 * <code>{{</code> (or Ctrl+Space) lists the variables in scope with their current value; ↑ / ↓ choose, Enter or Tab
 * inserts <code>name}}</code>, Esc closes.
 */
public final class VariableCompletion {
    /** The text after the last unclosed "{{" before the caret. */
    private static final Pattern OPEN = Pattern.compile("\\{\\{\\s*([\\w.$-]*)$");
    private static final int MAX_ITEMS = 60;

    public record Entry(String name, String value, String scope) {}

    private final Scene scene;
    private final Supplier<VariableContext> variables;
    private final Popup popup = new Popup();
    private final ListView<Entry> list = new ListView<>();
    /** Where the typed name starts (just after "{{") in the focused control. */
    private int start = -1;
    private Node target;

    private VariableCompletion(Scene scene, Supplier<VariableContext> variables) {
        this.scene = scene;
        this.variables = variables;
        list.getStyleClass().add("variable-completion");
        list.setPrefSize(520, 240);
        list.setFixedCellSize(30);
        list.setFocusTraversable(false);
        list.setCellFactory(v -> new EntryCell());
        list.setOnMouseClicked(e -> {
            if (e.getButton() == MouseButton.PRIMARY && e.getClickCount() >= 1 && list.getSelectionModel().getSelectedItem() != null) accept();
        });
        popup.getContent().add(list);
        popup.setAutoHide(true);
        popup.setAutoFix(true);
        popup.setHideOnEscape(true);
        popup.setOnHidden(e -> start = -1);

        scene.addEventFilter(KeyEvent.KEY_PRESSED, this::onKeyPressed);
        // after the typed character is in the text
        scene.addEventFilter(KeyEvent.KEY_TYPED, e -> Platform.runLater(this::update));
        scene.addEventFilter(KeyEvent.KEY_RELEASED, e -> {
            switch (e.getCode()) {
                case BACK_SPACE, DELETE, LEFT, RIGHT, HOME, END -> {
                    if (popup.isShowing()) update();
                }
                default -> { }
            }
        });
        scene.focusOwnerProperty().addListener((o, a, b) -> popup.hide());
    }

    /** Installs the completion on every text input of the scene, with the variables of the given supplier. */
    public static VariableCompletion install(Scene scene, Supplier<VariableContext> variables) {
        return new VariableCompletion(scene, variables);
    }

    // ------------------------------------------------------------------ keys

    private void onKeyPressed(KeyEvent e) {
        if (popup.isShowing()) {
            switch (e.getCode()) {
                case DOWN -> move(1);
                case UP -> move(-1);
                case PAGE_DOWN -> move(8);
                case PAGE_UP -> move(-8);
                case ENTER, TAB -> accept();
                case ESCAPE -> popup.hide();
                default -> {
                    return;
                }
            }
            e.consume();
        } else if (e.getCode() == KeyCode.SPACE && e.isShortcutDown()) {
            Node n = scene.getFocusOwner();
            if (editable(n)) {
                if (!open(n)) insert(n, caret(n), caret(n), "{{");
                Platform.runLater(this::update);
                e.consume();
            }
        }
    }

    private void move(int delta) {
        int size = list.getItems().size();
        if (size == 0) return;
        int i = Math.max(0, Math.min(size - 1, list.getSelectionModel().getSelectedIndex() + delta));
        list.getSelectionModel().select(i);
        list.scrollTo(Math.max(0, i - 3));
    }

    private void accept() {
        Entry entry = list.getSelectionModel().getSelectedItem();
        Node n = target;
        int from = start;
        popup.hide();
        if (entry == null || n == null || from < 0) return;
        String text = text(n);
        int caret = caret(n);
        String after = text.substring(caret);
        // replaces the typed part of the name and the rest of the name after the caret
        Matcher rest = Pattern.compile("^[\\w.$-]*").matcher(after);
        int end = caret + (rest.find() ? rest.end() : 0);
        boolean closed = text.startsWith("}}", end);
        insert(n, from, end, entry.name() + (closed ? "" : "}}"));
        if (closed) moveCaret(n, from + entry.name().length() + 2);
    }

    // ------------------------------------------------------------------ popup

    private void update() {
        Node n = scene.getFocusOwner();
        if (!editable(n)) {
            popup.hide();
            return;
        }
        String before = text(n).substring(0, Math.min(caret(n), text(n).length()));
        Matcher m = OPEN.matcher(before);
        if (!m.find()) {
            popup.hide();
            return;
        }
        String query = m.group(1);
        List<Entry> entries = entries(variables.get(), query);
        if (entries.isEmpty()) {
            popup.hide();
            return;
        }
        target = n;
        start = m.start(1);
        list.getItems().setAll(entries);
        list.getSelectionModel().select(0);
        list.scrollTo(0);
        list.setPrefHeight(Math.min(entries.size(), 8) * 30 + 10);
        if (!popup.isShowing()) {
            Point2D p = anchor(n, m.start());
            if (p == null) return;
            syncStyles();
            popup.show(scene.getWindow(), p.getX(), p.getY());
        }
    }

    private void syncStyles() {
        Scene ps = popup.getScene();
        ps.getStylesheets().setAll(scene.getStylesheets());
        ps.getRoot().getStyleClass().setAll(scene.getRoot().getStyleClass());
        ps.getRoot().getStyleClass().add("root");
    }

    /** The variables matching the typed text: names starting with it first, then names containing it. */
    public static List<Entry> entries(VariableContext v, String query) {
        Map<String, Entry> all = new LinkedHashMap<>();
        if (v != null) {
            add(all, v.local, "local");
            add(all, v.data, "data");
            add(all, v.environment, v.environmentName == null || v.environmentName.isBlank() ? "environment" : "environment " + v.environmentName);
            add(all, v.collection, "collection");
            add(all, v.globals, "global");
        }
        for (String d : DynamicVariables.names()) all.putIfAbsent(d, new Entry(d, "new value for each request", "dynamic"));
        String q = query.toLowerCase(Locale.ROOT);
        List<Entry> starts = new ArrayList<>();
        List<Entry> contains = new ArrayList<>();
        for (Entry e : all.values()) {
            String name = e.name().toLowerCase(Locale.ROOT);
            if (name.startsWith(q)) starts.add(e);
            else if (!q.isEmpty() && name.contains(q)) contains.add(e);
        }
        // the variables of the workspace before the dynamic ones
        starts.sort((a, b) -> Boolean.compare(a.scope().equals("dynamic"), b.scope().equals("dynamic")));
        starts.addAll(contains);
        return starts.size() > MAX_ITEMS ? starts.subList(0, MAX_ITEMS) : starts;
    }

    private static void add(Map<String, Entry> all, Map<String, String> scope, String label) {
        // the first scope wins: same precedence as when the request is sent
        scope.forEach((k, val) -> all.putIfAbsent(k, new Entry(k, secret(k) ? "••••••" : val, label)));
    }

    private static boolean secret(String key) {
        String k = key.toLowerCase(Locale.ROOT);
        return k.contains("password") || k.contains("secret") || k.endsWith("token") || k.contains("apikey") || k.contains("api_key");
    }

    // ------------------------------------------------------------------ controls

    private static boolean editable(Node n) {
        if (n instanceof TextInputControl t) return t.isEditable() && !t.isDisabled();
        return n instanceof GenericStyledArea<?, ?, ?> a && a.isEditable() && !a.isDisabled();
    }

    private static String text(Node n) {
        if (n instanceof TextInputControl t) return t.getText() == null ? "" : t.getText();
        return ((GenericStyledArea<?, ?, ?>) n).getText();
    }

    private static int caret(Node n) {
        if (n instanceof TextInputControl t) return t.getCaretPosition();
        return ((GenericStyledArea<?, ?, ?>) n).getCaretPosition();
    }

    private static void insert(Node n, int from, int to, String text) {
        if (n instanceof TextInputControl t) {
            t.replaceText(from, to, text);
            t.positionCaret(from + text.length());
        } else {
            GenericStyledArea<?, ?, ?> a = (GenericStyledArea<?, ?, ?>) n;
            a.replaceText(from, to, text);
            a.moveTo(from + text.length());
        }
    }

    private static void moveCaret(Node n, int pos) {
        if (n instanceof TextInputControl t) t.positionCaret(pos);
        else ((GenericStyledArea<?, ?, ?>) n).moveTo(pos);
    }

    /** True when the caret is already inside an unclosed "{{". */
    private static boolean open(Node n) {
        String before = text(n).substring(0, Math.min(caret(n), text(n).length()));
        return OPEN.matcher(before).find();
    }

    /** Screen position under the "{{" typed by the user. */
    private static Point2D anchor(Node n, int index) {
        if (n instanceof GenericStyledArea<?, ?, ?> a) {
            Bounds b = a.getCaretBounds().orElse(null);
            if (b != null) return new Point2D(b.getMinX(), b.getMaxY() + 2);
        } else {
            Rectangle2D r = null;
            try {
                if (n instanceof javafx.scene.control.TextField tf && tf.getSkin() instanceof TextFieldSkin s) r = s.getCharacterBounds(index);
                else if (n instanceof javafx.scene.control.TextArea ta && ta.getSkin() instanceof TextAreaSkin s) r = s.getCharacterBounds(index);
            } catch (RuntimeException ignored) {
                // fall back to the bottom left corner of the field
            }
            if (r != null) {
                Point2D p = n.localToScreen(r.getMinX(), r.getMaxY() + 2);
                if (p != null) return p;
            }
        }
        Bounds b = n.localToScreen(n.getBoundsInLocal());
        return b == null ? null : new Point2D(b.getMinX(), b.getMaxY());
    }

    private static final class EntryCell extends ListCell<Entry> {
        private final Label name = new Label();
        private final Label value = new Label();
        private final Label scope = new Label();
        private final HBox box;

        EntryCell() {
            name.getStyleClass().add("completion-name");
            value.getStyleClass().add("completion-value");
            scope.getStyleClass().add("completion-scope");
            value.setMinWidth(0);
            Region gap = new Region();
            HBox.setHgrow(gap, Priority.ALWAYS);
            HBox.setHgrow(value, Priority.SOMETIMES);
            box = new HBox(10, name, value, gap, scope);
            box.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
            // never wider than the list: no horizontal scroll bar, long values are cut with "…"
            setPrefWidth(0);
            name.setMinWidth(Region.USE_PREF_SIZE);
            scope.setMinWidth(Region.USE_PREF_SIZE);
        }

        @Override
        protected void updateItem(Entry e, boolean empty) {
            super.updateItem(e, empty);
            if (empty || e == null) {
                setGraphic(null);
                return;
            }
            name.setText(e.name());
            String v = e.value() == null ? "" : e.value().replaceAll("\\s+", " ");
            value.setText(v.length() > 60 ? v.substring(0, 60) + "…" : v);
            scope.setText(e.scope());
            setGraphic(box);
        }
    }
}
