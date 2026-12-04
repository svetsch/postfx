package io.postfx;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.postfx.engine.HttpEngine;
import io.postfx.engine.HttpResult;
import io.postfx.engine.ResolvedRequest;
import io.postfx.model.ProxyConfig;
import io.postfx.model.Settings;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.*;

class ProxyTest {

    @Test
    void bypassRules() {
        ProxyConfig p = new ProxyConfig("Corp", "proxy", 3128);
        p.bypass = "localhost, 127.0.0.1;*.internal  .corp.example  <local>, [::1]";
        assertTrue(p.bypasses("localhost"));
        assertTrue(p.bypasses("127.0.0.1"));
        assertTrue(p.bypasses("api.internal"));
        assertTrue(p.bypasses("internal"), "*.internal also matches the domain itself");
        assertTrue(p.bypasses("a.b.corp.example"));
        assertTrue(p.bypasses("corp.example"));
        assertTrue(p.bypasses("intranet"), "<local>: no dot");
        assertTrue(p.bypasses("[::1]"));
        assertTrue(p.bypasses("LOCALHOST"));
        assertFalse(p.bypasses("api.example.com"));
        assertFalse(p.bypasses("internal.example.com"));
        assertFalse(p.bypasses(null));
    }

    @Test
    void parseCommandLineSpec() {
        ProxyConfig p = ProxyConfig.parse("http://me:s%40cret@proxy.corp:3128");
        assertEquals("proxy.corp", p.host);
        assertEquals(3128, p.port);
        assertEquals("me", p.username);
        assertEquals("s@cret", p.password);
        ProxyConfig q = ProxyConfig.parse("10.0.0.1:8888");
        assertEquals("10.0.0.1", q.host);
        assertEquals(8888, q.port);
        assertFalse(q.hasCredentials());
        assertThrows(IllegalArgumentException.class, () -> ProxyConfig.parse("socks5://proxy:1080"));
    }

    @Test
    void activeProxySelection() {
        Settings s = new Settings();
        assertEquals(Settings.PROXY_SYSTEM, s.proxy, "system proxy by default, as before");
        assertEquals("System proxy", s.proxyLabel());
        ProxyConfig a = new ProxyConfig("Office", "proxy.office", 8080);
        ProxyConfig b = new ProxyConfig("VPN", "proxy.vpn", 3128);
        s.proxies.addAll(List.of(a, b));
        s.proxy = b.id;
        assertSame(b, s.activeProxy());
        assertEquals("VPN", s.proxyLabel());
        s.proxy = Settings.PROXY_NONE;
        assertNull(s.activeProxy());
        assertEquals("No proxy", s.proxyLabel());
    }

    @Test
    void requestsGoThroughTheActiveProxyWithAuthentication() throws Exception {
        List<String> seen = new CopyOnWriteArrayList<>();
        String expected = "Basic " + Base64.getEncoder().encodeToString("alice:pw".getBytes(StandardCharsets.UTF_8));
        HttpServer proxy = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        proxy.createContext("/", ex -> {
            if (!ex.getRequestURI().isAbsolute()) { // a direct request (bypassed host)
                seen.add("direct " + ex.getRequestURI());
                reply(ex, 200, "{\"via\":\"direct\"}");
                return;
            }
            if (!expected.equals(ex.getRequestHeaders().getFirst("Proxy-Authorization"))) {
                seen.add("challenge");
                ex.getResponseHeaders().add("Proxy-Authenticate", "Basic realm=\"corp\"");
                reply(ex, 407, "{}");
                return;
            }
            seen.add("proxied " + ex.getRequestURI());
            reply(ex, 200, "{\"via\":\"proxy\"}");
        });
        proxy.start();
        try {
            int port = proxy.getAddress().getPort();
            Settings s = new Settings();
            ProxyConfig p = new ProxyConfig("Corp", "127.0.0.1", port);
            p.username = "alice";
            p.password = "pw";
            p.bypass = "";
            s.proxies.add(p);
            s.proxy = p.id;
            HttpEngine http = new HttpEngine();

            HttpResult r = http.send(get("http://api.example.invalid/hello?x=1"), s);
            assertNull(r.error);
            assertEquals(200, r.status);
            assertEquals("{\"via\":\"proxy\"}", r.body);
            assertEquals(List.of("challenge", "proxied http://api.example.invalid/hello?x=1"), seen);

            // a bypassed host is reached directly
            seen.clear();
            p.bypass = "127.0.0.1";
            r = http.send(get("http://127.0.0.1:" + port + "/direct"), s);
            assertEquals("{\"via\":\"direct\"}", r.body);
            assertEquals(List.of("direct /direct"), seen);

            // wrong password: the 407 of the proxy is reported
            seen.clear();
            p.bypass = "";
            p.password = "wrong";
            r = http.send(get("http://api.example.invalid/hello"), s);
            assertTrue(r.failed() || r.status == 407, "407 expected, got " + r.status + " " + r.error);

            // "No proxy": connects directly
            seen.clear();
            s.proxy = Settings.PROXY_NONE;
            r = http.send(get("http://127.0.0.1:" + port + "/none"), s);
            assertEquals(List.of("direct /none"), seen);
        } finally {
            proxy.stop(0);
        }
    }

    private static ResolvedRequest get(String url) {
        ResolvedRequest r = new ResolvedRequest();
        r.url = url;
        return r;
    }

    private static void reply(HttpExchange ex, int code, String body) throws IOException {
        byte[] b = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().add("Content-Type", "application/json");
        ex.sendResponseHeaders(code, b.length);
        ex.getResponseBody().write(b);
        ex.close();
    }
}
