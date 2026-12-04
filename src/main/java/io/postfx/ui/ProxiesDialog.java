package io.postfx.ui;

import io.postfx.engine.HttpResult;
import io.postfx.engine.JsonUtil;
import io.postfx.engine.ResolvedRequest;
import io.postfx.model.ProxyConfig;
import io.postfx.model.Settings;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.util.StringConverter;

import java.util.ArrayList;
import java.util.List;

/** Proxy settings: the active proxy and the saved proxy configurations (add, duplicate, remove, test). */
final class ProxiesDialog {
    private ProxiesDialog() {}

    /** Edits a copy of the proxies; applied to the settings on OK. Returns true when something was applied. */
    static boolean show(AppContext ctx) {
        Settings s = ctx.workspace.settings;
        List<ProxyConfig> work = new ArrayList<>();
        for (ProxyConfig p : s.proxies) work.add(JsonUtil.copy(p));

        Dialog<ButtonType> d = Dialogs.own(new Dialog<>());
        d.setTitle("Proxies");
        d.setResizable(true);

        ComboBox<String> active = new ComboBox<>();
        active.setConverter(choiceConverter(work));
        Runnable refreshChoices = () -> {
            String value = active.getValue();
            active.getItems().setAll(choices(work));
            active.setValue(active.getItems().contains(value) ? value : Settings.PROXY_SYSTEM);
        };
        active.getItems().setAll(choices(work));
        active.setValue(active.getItems().contains(s.proxy) ? s.proxy : Settings.PROXY_SYSTEM);
        active.setMaxWidth(Double.MAX_VALUE);

        ListView<ProxyConfig> list = new ListView<>();
        list.getItems().setAll(work);
        list.setPrefWidth(220);
        list.setCellFactory(lv -> new ListCell<>() {
            @Override
            protected void updateItem(ProxyConfig p, boolean empty) {
                super.updateItem(p, empty);
                setText(empty || p == null ? null : p.name + "\n" + p.address());
            }
        });
        Button add = new Button("+ Add");
        Button duplicate = new Button("Duplicate");
        Button remove = new Button("Remove");

        TextField name = new TextField();
        TextField host = new TextField();
        host.setPromptText("proxy.example.com");
        TextField port = new TextField();
        port.setPrefColumnCount(6);
        TextField user = new TextField();
        user.setPromptText("optional");
        PasswordField password = new PasswordField();
        TextField bypass = new TextField();
        bypass.setPromptText("localhost, 127.0.0.1, *.internal, <local>");
        TextField testUrl = new TextField("https://example.com");
        Button test = new Button("Test");
        test.setTooltip(new Tooltip("Send a GET request to this URL through the selected proxy"));
        Label testResult = new Label();
        testResult.setWrapText(true);
        testResult.getStyleClass().add("hint");

        GridPane form = Dialogs.grid();
        int r = 0;
        form.addRow(r++, new Label("Name"), name);
        HBox hostPort = new HBox(6, host, new Label("Port"), port);
        hostPort.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(host, Priority.ALWAYS);
        form.addRow(r++, new Label("Host"), hostPort);
        form.addRow(r++, new Label("User name"), user);
        form.addRow(r++, new Label("Password"), password);
        form.addRow(r++, new Label("No proxy for"), bypass);
        Label hint = new Label("HTTP proxy, also used for https:// URLs (CONNECT). Hosts in \"No proxy for\" are reached directly: "
                + "names or addresses separated by commas, * as wildcard, <local> for names without a dot.");
        hint.setWrapText(true);
        hint.getStyleClass().add("hint");
        hint.setMaxWidth(420);
        form.add(hint, 1, r++);
        HBox testBox = new HBox(6, testUrl, test);
        HBox.setHgrow(testUrl, Priority.ALWAYS);
        form.addRow(r++, new Label("Test URL"), testBox);
        form.add(testResult, 1, r);

        boolean[] loading = {false};
        Runnable load = () -> {
            ProxyConfig p = list.getSelectionModel().getSelectedItem();
            form.setDisable(p == null);
            duplicate.setDisable(p == null);
            remove.setDisable(p == null);
            loading[0] = true;
            name.setText(p == null ? "" : p.name);
            host.setText(p == null ? "" : p.host);
            port.setText(p == null ? "" : String.valueOf(p.port));
            user.setText(p == null ? "" : p.username);
            password.setText(p == null ? "" : p.password);
            bypass.setText(p == null ? "" : p.bypass);
            testResult.setText("");
            loading[0] = false;
        };
        list.getSelectionModel().selectedItemProperty().addListener((o, a, b) -> load.run());
        java.util.function.Consumer<java.util.function.Consumer<ProxyConfig>> update = f -> {
            ProxyConfig p = list.getSelectionModel().getSelectedItem();
            if (loading[0] || p == null) return;
            f.accept(p);
            list.refresh();
            active.setConverter(choiceConverter(work));
        };
        name.textProperty().addListener((o, a, b) -> update.accept(p -> p.name = b.isBlank() ? "Proxy" : b.strip()));
        host.textProperty().addListener((o, a, b) -> update.accept(p -> p.host = b.strip()));
        port.textProperty().addListener((o, a, b) -> update.accept(p -> {
            try {
                p.port = Integer.parseInt(b.strip());
            } catch (NumberFormatException ignored) {
                // keep the last valid port
            }
        }));
        user.textProperty().addListener((o, a, b) -> update.accept(p -> p.username = b.strip()));
        password.textProperty().addListener((o, a, b) -> update.accept(p -> p.password = b));
        bypass.textProperty().addListener((o, a, b) -> update.accept(p -> p.bypass = b));

        add.setOnAction(e -> {
            ProxyConfig p = new ProxyConfig("Proxy " + (work.size() + 1), "", 8080);
            work.add(p);
            list.getItems().add(p);
            refreshChoices.run();
            list.getSelectionModel().select(p);
            name.requestFocus();
        });
        duplicate.setOnAction(e -> {
            ProxyConfig src = list.getSelectionModel().getSelectedItem();
            if (src == null) return;
            ProxyConfig p = JsonUtil.copy(src);
            p.id = io.postfx.model.Ids.newId();
            p.name = src.name + " (copy)";
            work.add(p);
            list.getItems().add(p);
            refreshChoices.run();
            list.getSelectionModel().select(p);
        });
        remove.setOnAction(e -> {
            ProxyConfig p = list.getSelectionModel().getSelectedItem();
            if (p == null) return;
            work.remove(p);
            list.getItems().remove(p);
            refreshChoices.run();
        });
        test.setOnAction(e -> {
            ProxyConfig p = list.getSelectionModel().getSelectedItem();
            if (p == null) return;
            if (p.host.isBlank()) {
                testResult.setText("Enter the host of the proxy first.");
                return;
            }
            Settings probe = JsonUtil.copy(s);
            probe.proxies = List.of(JsonUtil.copy(p));
            probe.proxy = p.id;
            ResolvedRequest req = new ResolvedRequest();
            req.url = testUrl.getText().strip().matches("(?i)^https?://.*") ? testUrl.getText().strip() : "https://" + testUrl.getText().strip();
            testResult.setText("Sending GET " + req.url + " through " + p.address() + "…");
            test.setDisable(true);
            ctx.http.sendAsync(req, probe).thenAccept(res -> Platform.runLater(() -> {
                test.setDisable(false);
                testResult.setText(describe(res, p));
            }));
        });

        VBox left = new VBox(6, list, new HBox(6, add, duplicate, remove));
        VBox.setVgrow(list, Priority.ALWAYS);
        HBox body = new HBox(12, left, form);
        HBox.setHgrow(form, Priority.ALWAYS);
        Label activeLabel = new Label("Active proxy");
        HBox top = new HBox(10, activeLabel, active);
        top.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(active, Priority.ALWAYS);
        Label systemHint = new Label("System proxy: the proxy of the operating system (or -Dhttp.proxyHost / -Dhttps.proxyHost). "
                + "No proxy: always connect directly.");
        systemHint.getStyleClass().add("hint");
        systemHint.setWrapText(true);
        VBox content = new VBox(10, top, systemHint, body);
        content.setPadding(new Insets(10));
        content.setPrefSize(760, 440);
        d.getDialogPane().setContent(content);
        d.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        if (!work.isEmpty()) list.getSelectionModel().select(s.activeProxy() != null ? indexOf(work, s.proxy) : 0);
        load.run();

        if (d.showAndWait().filter(b -> b == ButtonType.OK).isEmpty()) return false;
        work.removeIf(p -> p.host == null || p.host.isBlank());
        s.proxies = new ArrayList<>(work);
        String chosen = active.getValue();
        s.proxy = chosen == null || (!chosen.equals(Settings.PROXY_NONE) && !chosen.equals(Settings.PROXY_SYSTEM)
                && work.stream().noneMatch(p -> p.id.equals(chosen))) ? Settings.PROXY_SYSTEM : chosen;
        ctx.changed();
        ctx.status.set("Proxy: " + s.proxyLabel());
        return true;
    }

    private static int indexOf(List<ProxyConfig> list, String id) {
        for (int i = 0; i < list.size(); i++) if (list.get(i).id.equals(id)) return i;
        return 0;
    }

    static List<String> choices(List<ProxyConfig> proxies) {
        List<String> out = new ArrayList<>(List.of(Settings.PROXY_NONE, Settings.PROXY_SYSTEM));
        for (ProxyConfig p : proxies) out.add(p.id);
        return out;
    }

    static StringConverter<String> choiceConverter(List<ProxyConfig> proxies) {
        return new StringConverter<>() {
            @Override
            public String toString(String id) {
                if (id == null) return "";
                if (id.equals(Settings.PROXY_NONE)) return "No proxy";
                if (id.equals(Settings.PROXY_SYSTEM)) return "System proxy";
                for (ProxyConfig p : proxies) if (p.id.equals(id)) return p.name + " (" + p.address() + ")";
                return id;
            }

            @Override
            public String fromString(String s) {
                return s;
            }
        };
    }

    private static String describe(HttpResult res, ProxyConfig p) {
        if (res.failed()) return "✘ " + res.error;
        if (res.status == 407) return "✘ 407 Proxy Authentication Required: check the user name and password";
        return "✔ " + res.status + " " + res.statusText + " in " + res.timeMs + " ms through " + p.address();
    }
}
