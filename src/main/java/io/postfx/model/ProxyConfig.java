package io.postfx.model;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * A named HTTP proxy (also used for HTTPS through CONNECT). Several can be saved in the settings; one of them,
 * "No proxy" or "System proxy" is active ({@link Settings#proxy}).
 */
public class ProxyConfig {
    public String id = Ids.newId();
    public String name = "Proxy";
    public String host = "";
    public int port = 8080;
    /** Optional proxy authentication (Basic, answered when the proxy returns 407). */
    public String username = "";
    public String password = "";
    /** Hosts reached directly, separated by commas: {@code localhost, 127.0.0.1, *.internal, <local>}. */
    public String bypass = "localhost, 127.0.0.1, [::1]";

    public ProxyConfig() {}

    public ProxyConfig(String name, String host, int port) {
        this.name = name;
        this.host = host;
        this.port = port;
    }

    public boolean hasCredentials() {
        return username != null && !username.isBlank();
    }

    /** "host:port" for display. */
    public String address() {
        return (host == null ? "" : host.strip()) + ":" + port;
    }

    /**
     * True when the host must be reached without the proxy. Entries are host names or addresses, with {@code *} as
     * wildcard ({@code *.example.com} also matches {@code example.com}); {@code <local>} matches names without a dot.
     */
    public boolean bypasses(String targetHost) {
        if (targetHost == null || targetHost.isBlank() || bypass == null) return false;
        String h = stripBrackets(targetHost.strip().toLowerCase(Locale.ROOT));
        for (String raw : bypass.split("[,;\\s]+")) {
            String entry = stripBrackets(raw.strip().toLowerCase(Locale.ROOT));
            if (entry.isEmpty()) continue;
            if (entry.equals("<local>")) {
                if (!h.contains(".") && !h.contains(":")) return true;
                continue;
            }
            if (entry.equals(h)) return true;
            if (entry.contains("*")) {
                String regex = Pattern.quote(entry).replace("*", "\\E.*\\Q");
                if (h.matches(regex)) return true;
                if (entry.startsWith("*.") && h.equals(entry.substring(2))) return true;
            } else if (entry.startsWith(".") && (h.endsWith(entry) || h.equals(entry.substring(1)))) {
                return true;
            }
        }
        return false;
    }

    private static String stripBrackets(String s) {
        return s.startsWith("[") && s.endsWith("]") ? s.substring(1, s.length() - 1) : s;
    }

    /** Parses {@code http://user:password@host:port} or {@code host:port} (command line {@code --proxy}). */
    public static ProxyConfig parse(String spec) {
        String s = spec.strip();
        if (!s.contains("://")) s = "http://" + s;
        URI u = URI.create(s);
        if (!"http".equalsIgnoreCase(u.getScheme()) && !"https".equalsIgnoreCase(u.getScheme())) {
            throw new IllegalArgumentException("Only HTTP proxies are supported: " + spec);
        }
        if (u.getHost() == null) throw new IllegalArgumentException("Invalid proxy address: " + spec);
        ProxyConfig p = new ProxyConfig(u.getHost(), u.getHost(), u.getPort() > 0 ? u.getPort() : 8080);
        if (u.getRawUserInfo() != null) {
            String[] up = u.getRawUserInfo().split(":", 2);
            p.username = URLDecoder.decode(up[0], StandardCharsets.UTF_8);
            p.password = up.length > 1 ? URLDecoder.decode(up[1], StandardCharsets.UTF_8) : "";
        }
        return p;
    }

    @Override
    public String toString() {
        return name;
    }
}
