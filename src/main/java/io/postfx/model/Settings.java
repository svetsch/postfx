package io.postfx.model;

import java.util.ArrayList;
import java.util.List;

public class Settings {
    public int timeoutMs = 30000;
    public boolean followRedirects = true;
    public boolean verifySsl = true;
    public int scriptTimeoutMs = 30000;
    public int historyLimit = 100;
    public boolean darkTheme;
    /** Response tab shown after a request: body, tests, console, headers, auto (failures first) or keep. */
    public String responseTab = RESPONSE_TAB_BODY;
    /** Saved proxy configurations. */
    public List<ProxyConfig> proxies = new ArrayList<>();
    /** Active proxy: {@link #PROXY_NONE}, {@link #PROXY_SYSTEM} or the id of one of {@link #proxies}. */
    public String proxy = PROXY_SYSTEM;
    /** HTTP client of the code view and of the test document code (see io.postfx.io.HttpClientCode.Client ids). */
    public String codeClient = "curl";

    public static final String PROXY_NONE = "none";
    /** The operating system / JVM proxy settings (as before proxies could be configured). */
    public static final String PROXY_SYSTEM = "system";

    /** The active saved proxy, or null for "No proxy" / "System proxy" (or when the active one was deleted). */
    public ProxyConfig activeProxy() {
        if (proxy == null || proxies == null) return null;
        for (ProxyConfig p : proxies) if (proxy.equals(p.id)) return p;
        return null;
    }

    /** Human readable name of the active proxy setting. */
    public String proxyLabel() {
        ProxyConfig p = activeProxy();
        if (p != null) return p.name;
        return PROXY_NONE.equals(proxy) ? "No proxy" : "System proxy";
    }

    public static final String RESPONSE_TAB_BODY = "body";
    public static final String RESPONSE_TAB_TESTS = "tests";
    public static final String RESPONSE_TAB_CONSOLE = "console";
    public static final String RESPONSE_TAB_HEADERS = "headers";
    public static final String RESPONSE_TAB_AUTO = "auto";
    public static final String RESPONSE_TAB_KEEP = "keep";
}
