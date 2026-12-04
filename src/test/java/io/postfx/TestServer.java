package io.postfx;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

/** Tiny local API used by the tests: /login, /me, /echo, /items, /xml, /image (PNG), /pdf. */
public class TestServer implements AutoCloseable {
    private final HttpServer server;

    public TestServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/login", ex -> {
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            if (body.contains("\"secret\"")) {
                send(ex, 200, "{\"token\":\"abc123\",\"user\":{\"id\":7,\"name\":\"Ada\"}}");
            } else {
                send(ex, 401, "{\"error\":\"bad credentials\"}");
            }
        });
        server.createContext("/me", ex -> {
            String auth = ex.getRequestHeaders().getFirst("Authorization");
            if ("Bearer abc123".equals(auth)) send(ex, 200, "{\"id\":7,\"name\":\"Ada\",\"roles\":[\"admin\",\"dev\"]}");
            else send(ex, 401, "{\"error\":\"unauthorized\"}");
        });
        server.createContext("/echo", ex -> {
            StringBuilder sb = new StringBuilder("{\"method\":\"").append(ex.getRequestMethod()).append("\",\"query\":\"")
                    .append(ex.getRequestURI().getRawQuery() == null ? "" : ex.getRequestURI().getRawQuery()).append("\",\"headers\":{");
            boolean first = true;
            for (var e : ex.getRequestHeaders().entrySet()) {
                if (!first) sb.append(',');
                first = false;
                sb.append('"').append(e.getKey().toLowerCase()).append("\":\"").append(e.getValue().get(0).replace("\"", "\\\"")).append('"');
            }
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            sb.append("},\"body\":\"").append(body.replace("\\", "\\\\").replace("\"", "\\\"").replace("\r", "\\r").replace("\n", "\\n")).append("\"}");
            send(ex, 200, sb.toString());
        });
        server.createContext("/items", ex -> send(ex, 200, "[{\"id\":1,\"name\":\"a\"},{\"id\":2,\"name\":\"b\"}]"));
        server.createContext("/xml", ex -> {
            byte[] b = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><orders><order id=\"1\"><item sku=\"A-1\" qty=\"2\">Keyboard</item><total currency=\"CHF\">89.90</total></order><order id=\"2\"><item sku=\"B-7\" qty=\"1\">Mouse</item><total currency=\"CHF\">29.00</total></order></orders>"
                    .getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", "application/xml; charset=utf-8");
            ex.sendResponseHeaders(200, b.length);
            ex.getResponseBody().write(b);
            ex.close();
        });
        server.createContext("/image", ex -> sendBytes(ex, "image/png", png()));
        server.createContext("/pdf", ex -> sendBytes(ex, "application/pdf", pdf()));
        oauth();
        server.start();
    }

    // ------------------------------------------------------------------ minimal OAuth 2.0 server

    /** Tokens accepted by /secure. */
    public final java.util.Set<String> validTokens = java.util.concurrent.ConcurrentHashMap.newKeySet();
    public volatile String lastChallenge;
    public volatile int tokenRequests;
    public volatile String lastNonce;
    public volatile String lastScope;
    /** When set, ID tokens carry a wrong nonce (to test the client's replay protection). */
    public volatile boolean badNonce;

    /** Unsigned ID token for client "app" with the nonce of the last authorization request. */
    String idToken() {
        java.util.Base64.Encoder b64 = java.util.Base64.getUrlEncoder().withoutPadding();
        String header = b64.encodeToString("{\"alg\":\"none\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8));
        String payload = b64.encodeToString(("{\"iss\":\"" + url() + "\",\"aud\":\"app\",\"sub\":\"ada\",\"email\":\"ada@example.com\","
                + "\"nonce\":\"" + (badNonce ? "forged" : lastNonce) + "\",\"exp\":" + (System.currentTimeMillis() / 1000 + 3600) + "}")
                .getBytes(StandardCharsets.UTF_8));
        String jwt = header + "." + payload + ".";
        validTokens.add(jwt);
        return jwt;
    }

    private void oauth() {
        server.createContext("/oauth/authorize", ex -> {
            var q = io.postfx.engine.UrlUtil.parseQuery(ex.getRequestURI().toString());
            java.util.Map<String, String> p = new java.util.HashMap<>();
            q.forEach(kv -> p.put(kv.key, io.postfx.engine.UrlUtil.decode(kv.value)));
            lastChallenge = p.get("code_challenge");
            lastNonce = p.get("nonce");
            lastScope = p.getOrDefault("scope", "");
            String redirect = p.get("redirect_uri");
            String responseType = p.getOrDefault("response_type", "");
            String location = responseType.contains("token")
                    ? redirect + "#access_token=imp-token&token_type=bearer&expires_in=600&state=" + p.get("state")
                    + (responseType.contains("id_token") ? "&id_token=" + idToken() : "")
                    : redirect + "?code=code-123&state=" + p.get("state");
            ex.getResponseHeaders().add("Location", location);
            ex.sendResponseHeaders(302, -1);
            ex.close();
        });
        validTokens.add("imp-token");
        server.createContext("/oauth/token", ex -> {
            tokenRequests++;
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            java.util.Map<String, String> f = new java.util.HashMap<>();
            for (String part : body.split("&")) {
                int eq = part.indexOf('=');
                if (eq > 0) f.put(io.postfx.engine.UrlUtil.decode(part.substring(0, eq)), io.postfx.engine.UrlUtil.decode(part.substring(eq + 1)));
            }
            String basic = ex.getRequestHeaders().getFirst("Authorization");
            String client = basic != null && basic.startsWith("Basic ")
                    ? new String(java.util.Base64.getDecoder().decode(basic.substring(6)), StandardCharsets.UTF_8)
                    : f.get("client_id") + ":" + f.getOrDefault("client_secret", "");
            String grant = f.getOrDefault("grant_type", "");
            String token = null, refresh = null;
            int expires = 3600;
            switch (grant) {
                case "client_credentials" -> token = "app:s3cret".equals(client) ? "cc-token-" + f.getOrDefault("scope", "") : null;
                case "password" -> {
                    if ("ada".equals(f.get("username")) && "pw".equals(f.get("password"))) {
                        token = "pw-token";
                        refresh = "rt-1";
                        expires = 1; // immediately "expired" for the client (30 s margin)
                    }
                }
                case "refresh_token" -> {
                    if ("rt-1".equals(f.get("refresh_token"))) {
                        token = "refreshed-token";
                        refresh = "rt-2";
                    }
                }
                case "authorization_code" -> {
                    String verifier = f.get("code_verifier");
                    boolean pkceOk = lastChallenge == null || (verifier != null && lastChallenge.equals(io.postfx.engine.OAuth2Client.s256(verifier)));
                    if ("code-123".equals(f.get("code")) && pkceOk && client.startsWith("app")) token = "ac-token";
                }
                default -> { }
            }
            if (token == null) {
                send(ex, 400, "{\"error\":\"invalid_grant\",\"error_description\":\"bad credentials for " + grant + "\"}");
                return;
            }
            validTokens.add(token);
            String id = "authorization_code".equals(grant) && lastScope != null && lastScope.contains("openid") ? idToken() : null;
            send(ex, 200, "{\"access_token\":\"" + token + "\",\"token_type\":\"Bearer\",\"expires_in\":" + expires
                    + (refresh == null ? "" : ",\"refresh_token\":\"" + refresh + "\"")
                    + (id == null ? "" : ",\"id_token\":\"" + id + "\"") + "}");
        });
        server.createContext("/.well-known/openid-configuration", ex -> send(ex, 200, """
                {"issuer": "%1$s", "authorization_endpoint": "%1$s/oauth/authorize", "token_endpoint": "%1$s/oauth/token",
                 "userinfo_endpoint": "%1$s/userinfo", "jwks_uri": "%1$s/jwks", "scopes_supported": ["openid", "profile", "email"],
                 "code_challenge_methods_supported": ["S256"], "token_endpoint_auth_methods_supported": ["client_secret_post"],
                 "response_types_supported": ["code", "id_token token"]}""".formatted(url())));
        server.createContext("/userinfo", ex -> {
            String auth = ex.getRequestHeaders().getFirst("Authorization");
            if (auth != null && auth.startsWith("Bearer ") && validTokens.contains(auth.substring(7))) {
                send(ex, 200, "{\"sub\":\"ada\",\"name\":\"Ada Lovelace\",\"email\":\"ada@example.com\"}");
            } else {
                send(ex, 401, "{\"error\":\"invalid_token\"}");
            }
        });
        server.createContext("/secure", ex -> {
            String auth = ex.getRequestHeaders().getFirst("Authorization");
            String q = ex.getRequestURI().getRawQuery();
            String token = auth != null && auth.startsWith("Bearer ") ? auth.substring(7)
                    : q != null && q.startsWith("access_token=") ? q.substring("access_token=".length()) : null;
            if (token != null && validTokens.contains(token)) send(ex, 200, "{\"ok\":true,\"token\":\"" + token + "\"}");
            else send(ex, 401, "{\"error\":\"invalid_token\"}");
        });
    }

    public String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    private static void sendBytes(HttpExchange ex, String contentType, byte[] b) throws IOException {
        ex.getResponseHeaders().add("Content-Type", contentType);
        ex.sendResponseHeaders(200, b.length);
        ex.getResponseBody().write(b);
        ex.close();
    }

    /** A 480 x 300 PNG with a gradient, a circle and some text. */
    static byte[] png() throws IOException {
        java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(480, 300, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        java.awt.Graphics2D g = img.createGraphics();
        g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
        g.setPaint(new java.awt.GradientPaint(0, 0, new java.awt.Color(0xff6c37), 480, 300, new java.awt.Color(0x0969da)));
        g.fillRoundRect(0, 0, 480, 300, 40, 40);
        g.setColor(java.awt.Color.WHITE);
        g.fillOval(40, 60, 180, 180);
        g.setFont(new java.awt.Font(java.awt.Font.SANS_SERIF, java.awt.Font.BOLD, 34));
        g.drawString("PostFX", 250, 160);
        g.dispose();
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(img, "png", out);
        return out.toByteArray();
    }

    /** A two-page A4 PDF. */
    static byte[] pdf() throws IOException {
        try (org.apache.pdfbox.pdmodel.PDDocument d = new org.apache.pdfbox.pdmodel.PDDocument()) {
            var font = new org.apache.pdfbox.pdmodel.font.PDType1Font(org.apache.pdfbox.pdmodel.font.Standard14Fonts.FontName.HELVETICA_BOLD);
            for (int i = 1; i <= 2; i++) {
                var page = new org.apache.pdfbox.pdmodel.PDPage(org.apache.pdfbox.pdmodel.common.PDRectangle.A4);
                d.addPage(page);
                try (var cs = new org.apache.pdfbox.pdmodel.PDPageContentStream(d, page)) {
                    cs.setNonStrokingColor(new java.awt.Color(0xff6c37));
                    cs.addRect(72, 640, 451, 120);
                    cs.fill();
                    cs.beginText();
                    cs.setNonStrokingColor(java.awt.Color.BLACK);
                    cs.setFont(font, 26);
                    cs.newLineAtOffset(72, 600);
                    cs.showText("Invoice 2026-" + (40 + i) + "  -  page " + i + " of 2");
                    cs.endText();
                }
            }
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            d.save(out);
            return out.toByteArray();
        }
    }

    private static void send(HttpExchange ex, int code, String json) throws IOException {
        byte[] b = json.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().add("Content-Type", "application/json; charset=utf-8");
        ex.getResponseHeaders().add("X-Test", "yes");
        ex.sendResponseHeaders(code, b.length);
        ex.getResponseBody().write(b);
        ex.close();
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
