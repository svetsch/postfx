package io.postfx.ui;

import io.postfx.BuildInfo;
import javafx.event.ActionEvent;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.Separator;
import javafx.scene.control.Tooltip;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * About box: the version as users should read it (release or development build), one sentence on how
 * the build relates to the releases, then the build, runtime and data details, with "Copy details"
 * for bug reports.
 */
public final class AboutDialog {
    private AboutDialog() {}

    public static void show(AppContext ctx) {
        Label name = new Label("PostFX");
        name.getStyleClass().add("about-name");
        // the badge says "Modified": no need to repeat it in the version
        Label version = new Label(BuildInfo.shortVersion().replace(" (modified)", "").replace(", modified)", ")"));
        version.getStyleClass().add("about-version");
        Label badge = badge();
        HBox versionLine = new HBox(10, version, badge);
        versionLine.setAlignment(Pos.CENTER_LEFT);
        VBox title = new VBox(2, name, versionLine);
        String status = BuildInfo.releaseStatus();
        if (status != null) {
            Label s = new Label(status);
            s.getStyleClass().add("hint");
            s.setWrapText(true);
            s.setMaxWidth(440);
            title.getChildren().add(s);
        }
        HBox header = new HBox(16, AppIcons.view(64), title);
        header.setAlignment(Pos.CENTER_LEFT);

        Label tagline = new Label("API client and test runner: Postman compatible collections and scripts, "
                + "OpenAPI / Swagger / Insomnia / HAR / cURL import, test documents and Java (JUnit 5 + REST Assured) export.");
        tagline.setWrapText(true);
        tagline.setMaxWidth(520);

        Map<String, String> build = new LinkedHashMap<>(BuildInfo.buildDetails());
        build.remove("Version");
        build.remove("Build");
        String fullCommit = build.get("Commit");
        if (!BuildInfo.commit().equals("unknown")) build.put("Commit", BuildInfo.commit() + (BuildInfo.dirty() ? " + uncommitted changes" : ""));
        Map<String, String> data = new LinkedHashMap<>();
        data.put("Folder", ctx.store.file().getParent().toString());
        if (ctx.store.location() != null) data.put("Set by", capitalize(ctx.store.location().source().label));

        GridPane grid = new GridPane();
        grid.setHgap(16);
        grid.setVgap(5);
        ColumnConstraints keys = new ColumnConstraints();
        keys.setMinWidth(90);
        grid.getColumnConstraints().add(keys);
        int row = 0;
        row = section(grid, row, "Build", build, Map.of("Commit", fullCommit == null ? "" : fullCommit));
        row = section(grid, row, "Runtime", BuildInfo.runtimeDetails(), Map.of());
        section(grid, row, "Data", data, Map.of("Folder", "Workspace file: " + ctx.store.file()));

        VBox box = new VBox(12, header, tagline, new Separator(), grid);
        box.setPadding(new Insets(18, 22, 8, 22));

        Dialog<ButtonType> d = new Dialog<>();
        if (Dialogs.owner != null) d.initOwner(Dialogs.owner);
        AppIcons.apply(d.getDialogPane().getScene().getWindow());
        d.setTitle("About PostFX");
        d.getDialogPane().setContent(box);
        ButtonType copy = new ButtonType("Copy details", ButtonBar.ButtonData.LEFT);
        d.getDialogPane().getButtonTypes().addAll(copy, ButtonType.CLOSE);
        d.getDialogPane().lookupButton(copy).addEventFilter(ActionEvent.ACTION, e -> {
            StringBuilder sb = new StringBuilder(BuildInfo.describe());
            data.forEach((k, v) -> sb.append(String.format("%-12s %s%n", "Data " + k.toLowerCase() + ":", v)));
            ClipboardContent c = new ClipboardContent();
            c.putString(sb.toString());
            Clipboard.getSystemClipboard().setContent(c);
            ctx.status.set("Version details copied to the clipboard");
            e.consume();
        });
        d.showAndWait();
    }

    /** "Release" (green), "Development build" (amber) or "Modified" (red) next to the version. */
    private static Label badge() {
        BuildInfo.Kind kind = BuildInfo.kind();
        Label b = new Label(BuildInfo.dirty() && kind != BuildInfo.Kind.UNKNOWN ? "Modified" : kind.label);
        b.getStyleClass().addAll("about-badge",
                BuildInfo.dirty() ? "about-badge-modified" : kind == BuildInfo.Kind.RELEASE ? "about-badge-release" : "about-badge-dev");
        b.setVisible(kind != BuildInfo.Kind.UNKNOWN);
        b.setManaged(kind != BuildInfo.Kind.UNKNOWN);
        return b;
    }

    private static int section(GridPane grid, int row, String title, Map<String, String> values, Map<String, String> tooltips) {
        Label t = new Label(title);
        t.getStyleClass().add("section-title");
        if (row > 0) GridPane.setMargin(t, new Insets(8, 0, 0, 0));
        grid.add(t, 0, row++, 2, 1);
        for (Map.Entry<String, String> e : values.entrySet()) {
            Label k = new Label(e.getKey());
            k.getStyleClass().add("hint");
            Label v = new Label(e.getValue());
            v.setWrapText(true);
            v.setMaxWidth(430);
            String tip = tooltips.get(e.getKey());
            if (tip != null && !tip.isBlank()) v.setTooltip(new Tooltip(tip));
            grid.add(k, 0, row);
            grid.add(v, 1, row++);
        }
        return row;
    }

    private static String capitalize(String s) {
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }
}
