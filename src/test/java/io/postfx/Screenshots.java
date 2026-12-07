package io.postfx;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.postfx.io.WorkspaceStore;
import io.postfx.model.Auth;
import io.postfx.model.AuthType;
import io.postfx.model.BodyMode;
import io.postfx.model.Check;
import io.postfx.model.CheckOperator;
import io.postfx.model.CheckSource;
import io.postfx.model.Collection;
import io.postfx.model.Environment;
import io.postfx.model.ExtractSource;
import io.postfx.model.Extractor;
import io.postfx.model.Folder;
import io.postfx.model.KeyValue;
import io.postfx.model.RequestItem;
import io.postfx.model.VarScope;
import io.postfx.model.Workspace;
import io.postfx.ui.AppContext;
import io.postfx.ui.Dialogs;
import io.postfx.ui.MainWindow;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.embed.swing.SwingFXUtils;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.ToggleButton;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.Popup;
import javafx.stage.Stage;
import javafx.stage.Window;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.net.BindException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Screenshots for the README: a demo "Bookstore API" served locally, a collection that uses it, and the main screens.
 * Run with: mvn exec:java -Dexec.classpathScope=test -Dexec.mainClass=io.postfx.Screenshots -Dexec.args=docs/screenshots
 */
public class Screenshots extends Application {
    static Path out;
    static HttpServer server;
    static String baseUrl;

    public static void main(String[] args) throws Exception {
        out = Path.of(args.length > 0 ? args[0] : "docs/screenshots");
        Files.createDirectories(out);
        java.util.Locale.setDefault(java.util.Locale.ENGLISH); // dialog buttons ("Close", "Cancel") in English
        startServer();
        launch(Screenshots.class, args);
    }

    // ------------------------------------------------------------------ demo API

    static final String TOKEN = "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiJhZGEiLCJzY29wZSI6Im9yZGVycyJ9.k3Hq9vX2mJ8pTzQ";

    static void startServer() throws IOException {
        try {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 8080), 0);
        } catch (BindException e) {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        }
        baseUrl = "http://localhost:" + server.getAddress().getPort();
        server.createContext("/auth/login", ex -> {
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            if (body.contains("\"ada\"") && body.contains("\"correct-horse\"")) {
                json(ex, 200, """
                        {"access_token":"%s","token_type":"Bearer","expires_in":3600,"scope":"catalog orders"}""".formatted(TOKEN));
            } else {
                json(ex, 401, "{\"error\":\"invalid_credentials\",\"message\":\"Unknown user or wrong password\"}");
            }
        });
        server.createContext("/books", ex -> {
            String path = ex.getRequestURI().getPath();
            if (path.equals("/books") || path.equals("/books/")) {
                json(ex, 200, """
                        {"total":3,"page":1,"limit":10,"books":[\
                        {"id":101,"title":"Designing Reliable APIs","author":"Mara Lindqvist","year":2023,"price":39.90,"currency":"CHF","tags":["api","design"],"inStock":true},\
                        {"id":102,"title":"Testing Web Services in Practice","author":"Jonas Weber","year":2022,"price":34.50,"currency":"CHF","tags":["api","testing"],"inStock":true},\
                        {"id":117,"title":"The API Field Guide","author":"Priya Raman","year":2024,"price":45.00,"currency":"CHF","tags":["api","http","rest"],"inStock":false}]}""");
            } else {
                json(ex, 200, """
                        {"id":101,"title":"Designing Reliable APIs","author":"Mara Lindqvist","year":2023,"isbn":"978-3-16-148410-0",\
                        "pages":312,"price":39.90,"currency":"CHF","tags":["api","design"],"inStock":true,"stock":14}""");
            }
        });
        server.createContext("/orders", ex -> {
            if (!("Bearer " + TOKEN).equals(ex.getRequestHeaders().getFirst("Authorization"))) {
                json(ex, 401, "{\"error\":\"unauthorized\"}");
                return;
            }
            ex.getRequestBody().readAllBytes();
            String order = """
                    {"id":"ord_7Q2XK9","status":"%s","createdAt":"2026-12-04T09:41:27Z",\
                    "items":[{"bookId":101,"title":"Designing Reliable APIs","quantity":2,"unitPrice":39.90}],\
                    "total":79.80,"currency":"CHF","shipping":{"name":"Ada Lovelace","city":"Zürich","country":"CH"}}""";
            switch (ex.getRequestMethod()) {
                case "POST" -> {
                    ex.getResponseHeaders().add("Location", "/orders/ord_7Q2XK9");
                    json(ex, 201, order.formatted("pending"));
                }
                case "DELETE" -> {
                    latency();
                    ex.getResponseHeaders().add("X-Request-Id", "req_5c1f0e");
                    ex.sendResponseHeaders(204, -1);
                    ex.close();
                }
                default -> json(ex, 200, order.formatted("pending"));
            }
        });
        server.start();
    }

    static final java.util.Random RANDOM = new java.util.Random(7);

    /** A few tens of milliseconds, as a real API on the local network takes. */
    static void latency() {
        try {
            Thread.sleep(25 + RANDOM.nextInt(60));
        } catch (InterruptedException ignored) {
        }
    }

    static void json(HttpExchange ex, int status, String body) throws IOException {
        latency();
        byte[] b = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().add("Content-Type", "application/json; charset=utf-8");
        ex.getResponseHeaders().add("Cache-Control", "no-store");
        if (ex.getResponseHeaders().getFirst("X-Request-Id") == null) ex.getResponseHeaders().add("X-Request-Id", "req_8a41d2");
        ex.sendResponseHeaders(status, b.length);
        ex.getResponseBody().write(b);
        ex.close();
    }

    // ------------------------------------------------------------------ demo collection

    static Collection bookstore;
    static RequestItem login, search, getBook, createOrder, getOrder, cancelOrder;

    static Collection bookstore() {
        Collection c = new Collection("Bookstore API");
        c.description = "Catalog and order API of the demo bookstore.";
        c.auth = new Auth(AuthType.BEARER);
        c.auth.token = "{{token}}";
        c.variables.add(new KeyValue("apiVersion", "v2"));

        Folder auth = new Folder("Authentication");
        login = new RequestItem("Log in", "POST", "{{baseUrl}}/auth/login");
        login.request.auth = new Auth(AuthType.NONE);
        login.request.body.mode = BodyMode.RAW;
        login.request.body.rawLanguage = "json";
        login.request.body.raw = "{\n  \"username\": \"{{username}}\",\n  \"password\": \"{{password}}\"\n}";
        login.checks.add(new Check(CheckSource.STATUS, "", CheckOperator.EQUALS, "200"));
        login.checks.add(new Check(CheckSource.JSON_PATH, "$.token_type", CheckOperator.EQUALS, "Bearer"));
        login.extractors.add(new Extractor("token", ExtractSource.JSON_PATH, "$.access_token", VarScope.ENVIRONMENT));
        auth.items.add(login);

        Folder catalog = new Folder("Catalog");
        search = new RequestItem("Search books", "GET", "{{baseUrl}}/books?q=api&inStock=true&limit=10");
        search.description = "Full-text search in the catalog.";
        search.checks.add(new Check(CheckSource.STATUS, "", CheckOperator.EQUALS, "200"));
        search.checks.add(new Check(CheckSource.RESPONSE_TIME, "", CheckOperator.LESS_THAN, "500"));
        search.checks.add(new Check(CheckSource.HEADER, "Content-Type", CheckOperator.CONTAINS, "application/json"));
        search.checks.add(new Check(CheckSource.JSON_PATH, "$.books.length", CheckOperator.GREATER_OR_EQUAL, "1"));
        search.checks.add(new Check(CheckSource.JSON_PATH, "$.books[0].title", CheckOperator.IS_NOT_EMPTY, ""));
        search.extractors.add(new Extractor("bookId", ExtractSource.JSON_PATH, "$.books[0].id", VarScope.COLLECTION));
        search.extractors.add(new Extractor("bookTitle", ExtractSource.JSON_PATH, "$.books[0].title", VarScope.COLLECTION));
        search.testScript = """
                pm.test("every book has a price", () => {
                    pm.response.json().books.forEach(b => pm.expect(b.price).to.be.above(0));
                });""";
        catalog.items.add(search);
        getBook = new RequestItem("Get book", "GET", "{{baseUrl}}/books/{{bookId}}");
        getBook.checks.add(new Check(CheckSource.STATUS, "", CheckOperator.EQUALS, "200"));
        getBook.checks.add(new Check(CheckSource.JSON_PATH, "$.id", CheckOperator.EQUALS, "{{bookId}}"));
        catalog.items.add(getBook);

        Folder orders = new Folder("Orders");
        createOrder = new RequestItem("Create order", "POST", "{{baseUrl}}/orders");
        createOrder.request.headers.add(new KeyValue("Idempotency-Key", "{{$guid}}"));
        createOrder.request.body.mode = BodyMode.RAW;
        createOrder.request.body.rawLanguage = "json";
        createOrder.request.body.raw = """
                {
                  "items": [
                    { "bookId": {{bookId}}, "quantity": 2 }
                  ],
                  "shipping": {
                    "name": "Ada Lovelace",
                    "city": "Zürich",
                    "country": "CH"
                  }
                }""";
        createOrder.checks.add(new Check(CheckSource.STATUS, "", CheckOperator.EQUALS, "201"));
        createOrder.checks.add(new Check(CheckSource.HEADER, "Location", CheckOperator.MATCHES, "^/orders/ord_\\w+$"));
        createOrder.checks.add(new Check(CheckSource.JSON_PATH, "$.status", CheckOperator.EQUALS, "pending"));
        createOrder.checks.add(new Check(CheckSource.JSON_PATH, "$.items[0].bookId", CheckOperator.EQUALS, "{{bookId}}"));
        createOrder.checks.add(new Check(CheckSource.JSON_PATH, "$.total", CheckOperator.GREATER_THAN, "0"));
        createOrder.extractors.add(new Extractor("orderId", ExtractSource.JSON_PATH, "$.id", VarScope.COLLECTION));
        io.postfx.model.ResponseExample created = new io.postfx.model.ResponseExample("Order created", 201, "Created", """
                {
                  "id": "ord_7Q2XK9",
                  "status": "pending",
                  "items": [ { "bookId": 101, "quantity": 2, "unitPrice": 39.90 } ],
                  "total": 79.80,
                  "currency": "CHF"
                }""");
        created.headers.add(new KeyValue("Content-Type", "application/json"));
        created.headers.add(new KeyValue("Location", "/orders/ord_7Q2XK9"));
        createOrder.examples.add(created);
        io.postfx.model.ResponseExample outOfStock = new io.postfx.model.ResponseExample("Book out of stock", 409, "Conflict",
                """
                {
                  "error": "out_of_stock",
                  "message": "Only 1 copy left"
                }""");
        outOfStock.headers.add(new KeyValue("Content-Type", "application/json"));
        createOrder.examples.add(outOfStock);
        createOrder.testScript = """
                pm.test("total is quantity × unit price", () => {
                    const o = pm.response.json();
                    pm.expect(o.total).to.eql(o.items[0].quantity * o.items[0].unitPrice);
                });
                pm.test("ships to Switzerland", () => {
                    pm.expect(pm.response.json().shipping.country).to.eql("CH");
                });""";
        orders.items.add(createOrder);
        getOrder = new RequestItem("Get order", "GET", "{{baseUrl}}/orders/{{orderId}}");
        getOrder.checks.add(new Check(CheckSource.STATUS, "", CheckOperator.EQUALS, "200"));
        getOrder.checks.add(new Check(CheckSource.JSON_PATH, "$.id", CheckOperator.EQUALS, "{{orderId}}"));
        orders.items.add(getOrder);
        cancelOrder = new RequestItem("Cancel order", "DELETE", "{{baseUrl}}/orders/{{orderId}}");
        cancelOrder.checks.add(new Check(CheckSource.STATUS, "", CheckOperator.EQUALS, "204"));
        orders.items.add(cancelOrder);

        c.items.add(auth);
        c.items.add(catalog);
        c.items.add(orders);
        return c;
    }

    // ------------------------------------------------------------------ the run

    @Override
    public void start(Stage stage) throws Exception {
        Path home = Files.createTempDirectory("postfx-screens");
        System.setProperty("postfx.home", home.toString());
        WorkspaceStore store = WorkspaceStore.defaultStore();
        Workspace ws = store.load(); // the example collection and environment of a first start
        bookstore = bookstore();
        ws.collections.add(0, bookstore);
        Environment local = new Environment("Bookstore (local)");
        local.values.add(new KeyValue("baseUrl", baseUrl));
        local.values.add(new KeyValue("username", "ada"));
        KeyValue password = new KeyValue("password", "correct-horse");
        password.type = "secret";
        local.values.add(password);
        local.values.add(new KeyValue("token", ""));
        Environment staging = new Environment("Bookstore (staging)");
        staging.values.add(new KeyValue("baseUrl", "https://staging.bookstore.example"));
        staging.values.add(new KeyValue("username", "ada"));
        ws.environments.add(0, local);
        ws.environments.add(1, staging);
        ws.activeEnvironmentId = local.id;
        ws.settings.codeClient = "python";

        AppContext ctx = new AppContext(ws, store);
        MainWindow w = new MainWindow(ctx, stage, false);
        stage.setWidth(1360);
        stage.setHeight(900);
        stage.show();
        Scene scene = stage.getScene();

        long t = 800;
        step(t, () -> {
            closeWelcome(scene);
            hidePaths(scene, home);
            expandTree(scene);
            w.openRequest(login);
        });
        step(t += 700, () -> send(scene));
        // 1. a request with its response
        step(t += 2000, () -> w.openRequest(search));
        step(t += 700, () -> send(scene));
        step(t += 2500, () -> {
            hidePaths(scene, home);
            snap(scene, "request.png");
        });
        // 2. checks, extractors and their results
        step(t += 500, () -> w.openRequest(createOrder));
        step(t += 500, () -> selectTab(scene, "Checks"));
        step(t += 500, () -> send(scene));
        step(t += 2500, () -> selectTab(scene, "Test Results"));
        step(t += 1000, () -> snap(scene, "checks.png"));
        // 3. runner
        step(t += 500, () -> w.openRunner(bookstore, null));
        step(t += 1000, () -> clickRun(scene));
        step(t += 4000, () -> selectRunResult(scene, "Create order"));
        step(t += 800, () -> snap(scene, "runner.png"));
        // 4. dark theme: JSON body and the response tree
        step(t += 500, () -> {
            w.setDark(true);
            w.openRequest(createOrder);
        });
        step(t += 500, () -> {
            selectTab(scene, "Body");
            fireToggle(scene, "Tree");
        });
        step(t += 1500, () -> snap(scene, "dark.png"));
        step(t += 500, () -> w.setDark(false));
        // 5. HTTP client code with the variables replaced
        step(t += 500, () -> Dialogs.showCode(ctx, createOrder));
        step(t += 700, () -> resize("Code: ", 1060, 600));
        step(t += 1500, () -> snapWindow("Code: ", "code.png"));
        // response examples of a request
        step(t += 300, () -> closeWindow("Code: "));
        step(t += 300, () -> w.openRequest(createOrder));
        step(t += 500, () -> selectTab(scene, "Examples"));
        step(t += 1000, () -> snap(scene, "examples.png"));
        step(t += 300, () -> closeWindow("Code: "));
        // 6. test document export
        step(t += 500, () -> Dialogs.exportMarkdown(ctx, bookstore, null, null));
        step(t += 700, () -> {
            resize("Export test document", 1360, 820);
            tickCode("Export test document");
        });
        step(t += 2000, () -> {
            snapWindow("Export test document", "test-document.png");
            // the same document in Word, to open by hand for the README picture of a Word test document
            try {
                io.postfx.io.MarkdownExporter.Options o = new io.postfx.io.MarkdownExporter.Options();
                o.environment = ctx.activeEnvironment.get();
                o.globals = ctx.workspace.globals;
                o.lastResponses = new java.util.HashMap<>(ctx.lastResponses);
                o.checklist = true;
                Path docx = Path.of("target", "Bookstore API - test document.docx");
                Files.write(docx, io.postfx.io.DocumentFormat.WORD.render(io.postfx.io.MarkdownExporter.generate(bookstore, null, o),
                        "Bookstore API - test document"));
                System.out.println("wrote " + docx.toAbsolutePath());
            } catch (Exception e) {
                e.printStackTrace();
            }
        });
        step(t += 300, () -> closeWindow("Export test document"));
        // 7. variable completion
        step(t += 500, () -> w.openRequest(getOrder));
        step(t += 500, () -> selectTab(scene, "Params"));
        step(t += 1000, () -> {
            Node n = scene.lookup(".url-field");
            if (n instanceof TextInputControl tf) {
                tf.requestFocus();
                tf.setText("{{baseUrl}}/orders/{");
                tf.positionCaret(tf.getText().length());
                javafx.event.Event.fireEvent(tf, new KeyEvent(KeyEvent.KEY_TYPED, "{", "{", KeyCode.UNDEFINED, false, false, false, false));
            } else {
                System.out.println("no URL field found");
            }
        });
        step(t += 1500, () -> snapWithPopup(stage, "completion.png"));
        step(t += 500, () -> {
            System.out.println("SCREENSHOTS OK");
            ctx.shutdown();
            server.stop(0);
            Platform.exit();
            System.exit(0);
        });
    }

    // ------------------------------------------------------------------ helpers

    private static void closeWelcome(Scene scene) {
        for (Node n : scene.getRoot().lookupAll(".tab-pane")) {
            ((TabPane) n).getTabs().removeIf(tab -> "Welcome".equals(tab.getText()));
        }
    }

    /** The status bar shows the workspace file: a temporary folder of this run, replaced by the usual location. */
    private static void hidePaths(Scene scene, Path home) {
        for (Node n : scene.getRoot().lookupAll(".label")) {
            if (n instanceof Label l && l.getText() != null && l.getText().contains(home.toString()) && !l.textProperty().isBound()) {
                l.setText("~/.postfx/workspace.json");
            }
        }
    }

    /** Opens the folders of the demo collection and closes the example collection. */
    @SuppressWarnings("unchecked")
    private static void expandTree(Scene scene) {
        for (Node n : scene.getRoot().lookupAll(".tree-view")) {
            var tree = (javafx.scene.control.TreeView<Object>) n;
            if (tree.getRoot() == null) continue;
            for (var top : tree.getRoot().getChildren()) {
                if (top.getValue() == bookstore) {
                    top.setExpanded(true);
                    top.getChildren().forEach(c -> c.setExpanded(true));
                } else if (top.getValue() instanceof Collection) {
                    top.setExpanded(false);
                }
            }
        }
    }

    /** Selects and opens a request in the runner results, so its details show. */
    @SuppressWarnings("unchecked")
    private static void selectRunResult(Scene scene, String name) {
        for (Node n : scene.getRoot().lookupAll(".tree-view")) {
            var tree = (javafx.scene.control.TreeView<Object>) n;
            if (tree.getRoot() == null) continue;
            java.util.ArrayDeque<javafx.scene.control.TreeItem<Object>> todo = new java.util.ArrayDeque<>(List.of(tree.getRoot()));
            while (!todo.isEmpty()) {
                var ti = todo.pop();
                if (ti.getValue() instanceof io.postfx.engine.ExecutionResult r && name.equals(r.name)) {
                    ti.setExpanded(true);
                    tree.getSelectionModel().select(ti);
                    return;
                }
                todo.addAll(ti.getChildren());
            }
        }
    }

    private static void send(Scene scene) {
        scene.getAccelerators().entrySet().stream()
                .filter(e -> e.getKey().getName().contains("Enter"))
                .findFirst().ifPresent(e -> e.getValue().run());
    }

    private static void selectTab(Scene scene, String prefix) {
        for (Node n : scene.getRoot().lookupAll(".tab-pane")) {
            TabPane tp = (TabPane) n;
            tp.getTabs().stream().filter(tab -> tab.getText() != null && tab.getText().startsWith(prefix)).findFirst()
                    .ifPresent(tab -> tp.getSelectionModel().select(tab));
        }
    }

    private static void fireToggle(Scene scene, String text) {
        for (Node n : scene.getRoot().lookupAll(".toggle-button")) {
            if (n instanceof ToggleButton b && text.equals(b.getText()) && b.isVisible() && !b.isDisabled()) b.fire();
        }
    }

    private static void clickRun(Scene scene) {
        scene.getRoot().lookupAll(".send-button").stream()
                .filter(n -> n instanceof Button b && b.getText().contains("Run") && b.isVisible() && b.getScene() != null)
                .reduce((a, b) -> b)
                .ifPresent(n -> ((Button) n).fire());
    }

    private static Stage window(String titlePrefix) {
        for (Window w : List.copyOf(Window.getWindows())) {
            if (w instanceof Stage s && s.getTitle() != null && s.getTitle().startsWith(titlePrefix)) return s;
        }
        System.out.println("no window " + titlePrefix);
        return null;
    }

    private static void resize(String titlePrefix, double width, double height) {
        Stage s = window(titlePrefix);
        if (s == null) return;
        s.setWidth(width);
        s.setHeight(height);
        s.centerOnScreen();
    }

    private static void tickCode(String titlePrefix) {
        Stage s = window(titlePrefix);
        if (s == null) return;
        for (Node n : s.getScene().getRoot().lookupAll(".check-box")) {
            if (n instanceof CheckBox cb && cb.getText().startsWith("HTTP client code")) cb.setSelected(true);
            if (n instanceof CheckBox cb && cb.getText().startsWith("Pre-request")) cb.setSelected(false);
        }
    }

    private static void snapWindow(String titlePrefix, String file) {
        Stage s = window(titlePrefix);
        if (s != null) snap(s.getScene(), file);
    }

    private static void closeWindow(String titlePrefix) {
        Stage s = window(titlePrefix);
        if (s != null) s.close();
    }

    /** The main window with the completion popup drawn where it shows on screen. */
    private static void snapWithPopup(Stage stage, String file) {
        BufferedImage main = SwingFXUtils.fromFXImage(stage.getScene().snapshot(null), null);
        Graphics2D g = main.createGraphics();
        double originX = stage.getX() + stage.getScene().getX();
        double originY = stage.getY() + stage.getScene().getY();
        for (Window w : List.copyOf(Window.getWindows())) {
            if (w instanceof Popup p && p.isShowing() && p.getScene().getRoot().lookup(".variable-completion") != null) {
                BufferedImage popup = SwingFXUtils.fromFXImage(p.getScene().snapshot(null), null);
                g.drawImage(popup, (int) Math.round(p.getX() - originX), (int) Math.round(p.getY() - originY), null);
            }
        }
        g.dispose();
        write(main, file);
    }

    private static void snap(Scene scene, String file) {
        write(SwingFXUtils.fromFXImage(scene.snapshot(null), null), file);
    }

    private static void write(BufferedImage img, String file) {
        try {
            // opaque RGB: smaller files, and no transparent corners on GitHub's dark theme
            BufferedImage rgb = new BufferedImage(img.getWidth(), img.getHeight(), BufferedImage.TYPE_INT_RGB);
            Graphics2D g = rgb.createGraphics();
            g.drawImage(img, 0, 0, null);
            g.dispose();
            ImageIO.write(rgb, "png", out.resolve(file).toFile());
            System.out.println("wrote " + file + " (" + img.getWidth() + "x" + img.getHeight() + ")");
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private static void step(long delayMs, Runnable r) {
        Thread th = new Thread(() -> {
            try {
                Thread.sleep(delayMs);
            } catch (InterruptedException ignored) {
            }
            Platform.runLater(() -> {
                try {
                    r.run();
                } catch (Throwable e) {
                    e.printStackTrace();
                }
            });
        });
        th.setDaemon(true);
        th.start();
    }
}
