package io.postfx.io;

import io.postfx.engine.JsonUtil;
import io.postfx.engine.RequestPreparer;
import io.postfx.engine.UrlUtil;
import io.postfx.engine.VariableContext;
import io.postfx.engine.VariableResolver;
import io.postfx.model.Auth;
import io.postfx.model.KeyValue;
import io.postfx.model.Request;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.function.Function;

/**
 * Code for the usual HTTP clients (cURL, Wget, HTTPie, PowerShell, Python, JavaScript, Java, raw HTTP) sending a
 * request, with every variable replaced by its value and the auth of the request (or the inherited one) applied.
 */
public final class HttpClientCode {
    public static final String MASK = "••••••";

    public enum Client {
        CURL("curl", "cURL (bash)", "bash"),
        CURL_WINDOWS("curl-windows", "cURL (Windows cmd)", "bat"),
        POWERSHELL("powershell", "PowerShell", "powershell"),
        WGET("wget", "Wget", "bash"),
        HTTPIE("httpie", "HTTPie", "bash"),
        PYTHON("python", "Python (requests)", "python"),
        JAVASCRIPT("fetch", "JavaScript (fetch)", "javascript"),
        JAVA("java", "Java (HttpClient)", "java"),
        HTTP("http", "Raw HTTP", "http");

        public final String id;
        public final String label;
        /** Language of Markdown code fences and of the highlighting. */
        public final String language;

        Client(String id, String label, String language) {
            this.id = id;
            this.label = label;
            this.language = language;
        }

        /** The client with this id (or name, case ignored), cURL when unknown. */
        public static Client of(String id) {
            for (Client c : values()) {
                if (c.id.equalsIgnoreCase(id) || c.name().equalsIgnoreCase(id)) return c;
            }
            return CURL;
        }

        public static List<String> ids() {
            return java.util.Arrays.stream(values()).map(c -> c.id).toList();
        }

        @Override
        public String toString() {
            return label;
        }
    }

    public enum BodyKind { NONE, TEXT, FORM, MULTIPART, FILE }

    /** The request with variables replaced and auth applied, as the code generators need it. */
    public static final class Spec {
        public String method = "GET";
        public String url = "";
        public final List<KeyValue> headers = new ArrayList<>();
        /** Basic auth, written with the native option of the client when it has one. */
        public String basicUser;
        public String basicPassword;
        public BodyKind bodyKind = BodyKind.NONE;
        public String text = "";
        /** Form fields; for multipart, {@link KeyValue#isFile()} fields hold a file path. */
        public final List<KeyValue> fields = new ArrayList<>();
        public String file = "";
        /** Variables without a value, left as {{name}}. */
        public final Set<String> unresolved = new LinkedHashSet<>();
        public final List<String> warnings = new ArrayList<>();

        public String header(String name) {
            for (KeyValue h : headers) if (h.key.equalsIgnoreCase(name)) return h.value;
            return null;
        }

        /** Headers with Basic auth turned into an Authorization header, for clients without a Basic auth option. */
        public List<KeyValue> headersWithAuth() {
            List<KeyValue> out = new ArrayList<>(headers);
            if (basicUser != null && header("Authorization") == null) {
                String value = MASK.equals(basicPassword) ? "Basic " + MASK
                        : "Basic " + Base64.getEncoder().encodeToString((basicUser + ":" + basicPassword).getBytes(StandardCharsets.UTF_8));
                out.add(new KeyValue("Authorization", value));
            }
            return out;
        }
    }

    private HttpClientCode() {}

    // ------------------------------------------------------------------ spec

    /**
     * Resolves the request.
     *
     * @param auth            the effective auth (inherited auth already looked up), or null
     * @param maskCredentials replaces passwords, tokens and API key values of the auth by {@link #MASK}
     */
    public static Spec spec(Request request, Auth auth, VariableContext vars, boolean maskCredentials) {
        VariableContext v = vars == null ? new VariableContext() : vars;
        Spec s = new Spec();
        Function<String, String> r = text -> resolve(text, v, s);
        Function<String, String> secret = text -> maskCredentials && text != null && !text.isBlank() ? MASK : r.apply(text);

        String method = r.apply(request.method == null || request.method.isBlank() ? "GET" : request.method.strip());
        s.method = method.toUpperCase(Locale.ROOT);
        String url = r.apply(RequestPreparer.applyPathVariables(request.url == null ? "" : request.url.strip(), request.pathVariables));
        if (!url.isEmpty() && !url.matches("(?i)^[a-z][a-z0-9+.-]*://.*") && !url.startsWith("{{")) url = "http://" + url;
        s.url = url;
        for (KeyValue h : request.headers) {
            if (h.enabled && h.key != null && !h.key.isBlank()) s.headers.add(new KeyValue(r.apply(h.key.strip()), r.apply(h.value)));
        }

        if (auth != null) {
            switch (auth.type) {
                case BASIC -> {
                    s.basicUser = r.apply(auth.username);
                    s.basicPassword = secret.apply(auth.password);
                }
                case BEARER -> authHeader(s, "Authorization", "Bearer " + secret.apply(auth.token));
                case APIKEY -> {
                    String k = r.apply(auth.apiKey);
                    if (k != null && !k.isBlank()) {
                        if ("query".equalsIgnoreCase(auth.apiIn)) s.url = UrlUtil.appendQueryParam(s.url, k, secret.apply(auth.apiValue));
                        else authHeader(s, k, secret.apply(auth.apiValue));
                    }
                }
                case OAUTH2, OIDC -> {
                    var o = auth.oauth2;
                    String token = o == null ? "" : r.apply(o.tokenForRequests());
                    if (token == null || token.isBlank()) {
                        s.warnings.add(auth.type.label + ": no token yet (Auth tab › Get New Access Token), the request is shown without it");
                    } else {
                        token = maskCredentials ? MASK : token;
                        if ("query".equalsIgnoreCase(o.addTokenTo)) {
                            String name = o.queryParamName == null || o.queryParamName.isBlank() ? "access_token" : o.queryParamName;
                            s.url = UrlUtil.appendQueryParam(s.url, name, token);
                        } else {
                            String prefix = o.headerPrefix == null ? "" : r.apply(o.headerPrefix).strip();
                            authHeader(s, "Authorization", prefix.isEmpty() ? token : prefix + " " + token);
                        }
                    }
                }
                default -> { }
            }
        }

        var body = request.body;
        if (body != null) {
            switch (body.mode) {
                case RAW -> {
                    String text = r.apply(body.raw == null ? "" : body.raw);
                    if (!text.isEmpty()) {
                        s.bodyKind = BodyKind.TEXT;
                        s.text = text;
                        if (s.header("Content-Type") == null) s.headers.add(new KeyValue("Content-Type", body.contentTypeForRaw()));
                    }
                }
                case GRAPHQL -> {
                    var node = JsonUtil.MAPPER.createObjectNode();
                    node.put("query", r.apply(body.graphqlQuery == null ? "" : body.graphqlQuery));
                    var parsed = JsonUtil.tryParse(r.apply(body.graphqlVariables));
                    if (parsed != null) node.set("variables", parsed);
                    s.bodyKind = BodyKind.TEXT;
                    s.text = JsonUtil.toPrettyJson(node);
                    if (s.header("Content-Type") == null) s.headers.add(new KeyValue("Content-Type", "application/json"));
                }
                case URLENCODED -> {
                    for (KeyValue kv : body.urlencoded) {
                        if (kv.enabled && kv.key != null && !kv.key.isBlank()) s.fields.add(new KeyValue(r.apply(kv.key), r.apply(kv.value)));
                    }
                    s.bodyKind = BodyKind.FORM;
                    if (s.header("Content-Type") == null) s.headers.add(new KeyValue("Content-Type", "application/x-www-form-urlencoded"));
                }
                case FORMDATA -> {
                    for (KeyValue kv : body.formdata) {
                        if (!kv.enabled || kv.key == null || kv.key.isBlank()) continue;
                        KeyValue f = new KeyValue(r.apply(kv.key), r.apply(kv.value));
                        f.type = kv.type;
                        s.fields.add(f);
                    }
                    s.bodyKind = BodyKind.MULTIPART;
                    // the client writes the boundary
                    s.headers.removeIf(h -> h.key.equalsIgnoreCase("Content-Type") && h.value.toLowerCase(Locale.ROOT).startsWith("multipart/"));
                }
                case BINARY -> {
                    String file = r.apply(body.binaryFile);
                    if (file != null && !file.isBlank()) {
                        s.bodyKind = BodyKind.FILE;
                        s.file = file;
                    }
                }
                default -> { }
            }
        }
        return s;
    }

    private static String resolve(String text, VariableContext v, Spec s) {
        if (text == null) return "";
        String out = v.resolve(text);
        Matcher m = VariableResolver.PLACEHOLDER.matcher(out);
        while (m.find()) s.unresolved.add(m.group(1));
        return out;
    }

    private static void authHeader(Spec s, String name, String value) {
        String existing = s.header(name);
        if (existing == null || existing.isBlank()) {
            s.headers.removeIf(h -> h.key.equalsIgnoreCase(name));
            s.headers.add(new KeyValue(name, value));
        }
    }

    // ------------------------------------------------------------------ generators

    public static String generate(Client client, Request request, Auth auth, VariableContext vars) {
        return generate(client, spec(request, auth, vars, false));
    }

    public static String generate(Client client, Spec s) {
        return switch (client) {
            case CURL -> curl(s);
            case CURL_WINDOWS -> curlWindows(s);
            case POWERSHELL -> powershell(s);
            case WGET -> wget(s);
            case HTTPIE -> httpie(s);
            case PYTHON -> python(s);
            case JAVASCRIPT -> javascript(s);
            case JAVA -> java(s);
            case HTTP -> rawHttp(s);
        };
    }

    // ---- cURL

    private static String curl(Spec s) {
        List<String> args = new ArrayList<>();
        args.add("curl --location" + (s.method.equals("GET") ? "" : " --request " + s.method) + " " + sh(s.url));
        for (KeyValue h : s.headers) args.add("--header " + sh(h.key + ": " + h.value));
        if (s.basicUser != null) args.add("--user " + sh(s.basicUser + ":" + s.basicPassword));
        switch (s.bodyKind) {
            case TEXT -> args.add("--data-raw " + sh(s.text));
            case FORM -> s.fields.forEach(f -> args.add("--data-urlencode " + sh(f.key + "=" + f.value)));
            case MULTIPART -> s.fields.forEach(f -> args.add("--form " + sh(f.key + "=" + (f.isFile() ? "@" + f.value : f.value))));
            case FILE -> args.add("--data-binary " + sh("@" + s.file));
            default -> { }
        }
        return String.join(" \\\n  ", args);
    }

    private static String curlWindows(Spec s) {
        List<String> args = new ArrayList<>();
        args.add("curl.exe --location" + (s.method.equals("GET") ? "" : " --request " + s.method) + " " + cmd(s.url));
        for (KeyValue h : s.headers) args.add("--header " + cmd(h.key + ": " + h.value));
        if (s.basicUser != null) args.add("--user " + cmd(s.basicUser + ":" + s.basicPassword));
        switch (s.bodyKind) {
            case TEXT -> args.add("--data-raw " + cmd(oneLine(s.text)));
            case FORM -> s.fields.forEach(f -> args.add("--data-urlencode " + cmd(f.key + "=" + f.value)));
            case MULTIPART -> s.fields.forEach(f -> args.add("--form " + cmd(f.key + "=" + (f.isFile() ? "@" + f.value : f.value))));
            case FILE -> args.add("--data-binary " + cmd("@" + s.file));
            default -> { }
        }
        return String.join(" ^\n  ", args);
    }

    // ---- PowerShell

    private static String powershell(Spec s) {
        StringBuilder sb = new StringBuilder();
        String contentType = null;
        List<KeyValue> headers = new ArrayList<>();
        for (KeyValue h : s.headersWithAuth()) {
            if (h.key.equalsIgnoreCase("Content-Type")) contentType = h.value;
            else headers.add(h);
        }
        if (!headers.isEmpty()) {
            sb.append("$headers = @{\n");
            for (KeyValue h : headers) sb.append("    ").append(ps(h.key)).append(" = ").append(ps(h.value)).append('\n');
            sb.append("}\n");
        }
        String bodyArg = "";
        switch (s.bodyKind) {
            case TEXT -> {
                sb.append(s.text.contains("\n") && !s.text.contains("\n'@")
                        ? "$body = @'\n" + s.text + "\n'@\n" : "$body = " + ps(s.text) + "\n");
                bodyArg = " -Body $body";
            }
            case FORM -> {
                sb.append("$body = @{\n");
                for (KeyValue f : s.fields) sb.append("    ").append(ps(f.key)).append(" = ").append(ps(f.value)).append('\n');
                sb.append("}\n");
                bodyArg = " -Body $body";
            }
            case MULTIPART -> {
                sb.append("# -Form needs PowerShell 7 or later\n$form = @{\n");
                for (KeyValue f : s.fields) {
                    sb.append("    ").append(ps(f.key)).append(" = ").append(f.isFile() ? "Get-Item -LiteralPath " + ps(f.value) : ps(f.value)).append('\n');
                }
                sb.append("}\n");
                bodyArg = " -Form $form";
            }
            case FILE -> bodyArg = " -InFile " + ps(s.file);
            default -> { }
        }
        sb.append("$response = Invoke-WebRequest -Uri ").append(ps(s.url)).append(" -Method ").append(psMethod(s.method));
        if (!headers.isEmpty()) sb.append(" -Headers $headers");
        if (contentType != null && s.bodyKind != BodyKind.MULTIPART) sb.append(" -ContentType ").append(ps(contentType));
        sb.append(bodyArg).append(" -UseBasicParsing\n");
        sb.append("$response.StatusCode\n$response.Content");
        return sb.toString();
    }

    private static String psMethod(String m) {
        return switch (m) {
            case "GET", "POST", "PUT", "DELETE", "PATCH", "HEAD", "OPTIONS", "TRACE" -> m.charAt(0) + m.substring(1).toLowerCase(Locale.ROOT);
            default -> ps(m);
        };
    }

    // ---- Wget

    private static String wget(Spec s) {
        List<String> args = new ArrayList<>();
        StringBuilder head = new StringBuilder();
        args.add("wget --quiet --method " + s.method + " --content-on-error --output-document -");
        for (KeyValue h : s.headers) args.add("--header " + sh(h.key + ": " + h.value));
        if (s.basicUser != null) {
            args.add("--user " + sh(s.basicUser));
            args.add("--password " + sh(s.basicPassword));
            args.add("--auth-no-challenge");
        }
        switch (s.bodyKind) {
            case TEXT -> args.add("--body-data " + sh(s.text));
            case FORM -> args.add("--body-data " + sh(formEncoded(s.fields)));
            case MULTIPART -> head.append("# Wget cannot send multipart/form-data: use cURL or HTTPie for this request\n");
            case FILE -> args.add("--body-file " + sh(s.file));
            default -> { }
        }
        args.add(sh(s.url));
        return head + String.join(" \\\n  ", args);
    }

    // ---- HTTPie

    private static String httpie(Spec s) {
        List<String> args = new ArrayList<>();
        String mode = s.bodyKind == BodyKind.FORM ? " --form" : s.bodyKind == BodyKind.MULTIPART ? " --multipart" : "";
        args.add("http --ignore-stdin" + mode + (s.basicUser != null ? " --auth " + sh(s.basicUser + ":" + s.basicPassword) : "")
                + " " + s.method + " " + sh(s.url));
        for (KeyValue h : s.headers) {
            if (s.bodyKind == BodyKind.FORM && h.key.equalsIgnoreCase("Content-Type") && h.value.startsWith("application/x-www-form-urlencoded")) continue;
            args.add(sh(h.key + ":" + h.value));
        }
        switch (s.bodyKind) {
            case TEXT -> args.add("--raw " + sh(s.text));
            case FORM -> s.fields.forEach(f -> args.add(sh(f.key + "=" + f.value)));
            case MULTIPART -> s.fields.forEach(f -> args.add(sh(f.key + (f.isFile() ? "@" : "=") + f.value)));
            case FILE -> {
                args.set(0, args.get(0).replace("http --ignore-stdin", "http"));
                args.add("< " + sh(s.file));
            }
            default -> { }
        }
        return String.join(" \\\n  ", args);
    }

    // ---- Python

    private static String python(Spec s) {
        StringBuilder sb = new StringBuilder("import requests\n\n");
        sb.append("url = ").append(py(s.url)).append("\n");
        List<KeyValue> headers = new ArrayList<>(s.headers);
        if (s.bodyKind == BodyKind.FORM) headers.removeIf(h -> h.key.equalsIgnoreCase("Content-Type"));
        if (!headers.isEmpty()) {
            sb.append("headers = {\n");
            for (KeyValue h : headers) sb.append("    ").append(py(h.key)).append(": ").append(py(h.value)).append(",\n");
            sb.append("}\n");
        }
        List<String> kwargs = new ArrayList<>();
        if (!headers.isEmpty()) kwargs.add("headers=headers");
        switch (s.bodyKind) {
            case TEXT -> {
                sb.append("payload = ").append(pyText(s.text)).append("\n");
                kwargs.add("data=payload.encode(\"utf-8\")");
            }
            case FORM -> {
                sb.append("payload = {\n");
                for (KeyValue f : s.fields) sb.append("    ").append(py(f.key)).append(": ").append(py(f.value)).append(",\n");
                sb.append("}\n");
                kwargs.add("data=payload");
            }
            case MULTIPART -> {
                List<KeyValue> files = s.fields.stream().filter(KeyValue::isFile).toList();
                List<KeyValue> values = s.fields.stream().filter(f -> !f.isFile()).toList();
                if (!values.isEmpty()) {
                    sb.append("payload = {\n");
                    for (KeyValue f : values) sb.append("    ").append(py(f.key)).append(": ").append(py(f.value)).append(",\n");
                    sb.append("}\n");
                    kwargs.add("data=payload");
                }
                if (!files.isEmpty()) {
                    sb.append("files = {\n");
                    for (KeyValue f : files) sb.append("    ").append(py(f.key)).append(": open(").append(py(f.value)).append(", \"rb\"),\n");
                    sb.append("}\n");
                    kwargs.add("files=files");
                }
            }
            case FILE -> kwargs.add("data=open(" + py(s.file) + ", \"rb\")");
            default -> { }
        }
        if (s.basicUser != null) kwargs.add("auth=(" + py(s.basicUser) + ", " + py(s.basicPassword) + ")");
        sb.append("\nresponse = requests.request(").append(py(s.method)).append(", url");
        for (String k : kwargs) sb.append(", ").append(k);
        sb.append(")\nprint(response.status_code)\nprint(response.text)");
        return sb.toString();
    }

    // ---- JavaScript

    private static String javascript(Spec s) {
        StringBuilder sb = new StringBuilder();
        List<KeyValue> headers = new ArrayList<>(s.headersWithAuth());
        String body = null;
        switch (s.bodyKind) {
            case TEXT -> body = js(s.text);
            case FORM -> {
                headers.removeIf(h -> h.key.equalsIgnoreCase("Content-Type"));
                StringBuilder p = new StringBuilder("new URLSearchParams([\n");
                for (KeyValue f : s.fields) p.append("    [").append(js(f.key)).append(", ").append(js(f.value)).append("],\n");
                body = p.append("  ])").toString();
            }
            case MULTIPART -> {
                boolean files = s.fields.stream().anyMatch(KeyValue::isFile);
                if (files) sb.append("import fs from \"node:fs\";\n\n");
                sb.append("const form = new FormData();\n");
                for (KeyValue f : s.fields) {
                    sb.append("form.append(").append(js(f.key)).append(", ");
                    if (f.isFile()) {
                        String name = java.nio.file.Path.of(f.value).getFileName() == null ? f.value : java.nio.file.Path.of(f.value).getFileName().toString();
                        sb.append("await fs.openAsBlob(").append(js(f.value)).append("), ").append(js(name));
                    } else {
                        sb.append(js(f.value));
                    }
                    sb.append(");\n");
                }
                sb.append('\n');
                body = "form";
            }
            case FILE -> {
                sb.append("import fs from \"node:fs\";\n\n");
                body = "await fs.openAsBlob(" + js(s.file) + ")";
            }
            default -> { }
        }
        sb.append("const response = await fetch(").append(js(s.url)).append(", {\n");
        sb.append("  method: ").append(js(s.method)).append(",\n");
        if (!headers.isEmpty()) {
            sb.append("  headers: {\n");
            for (KeyValue h : headers) sb.append("    ").append(js(h.key)).append(": ").append(js(h.value)).append(",\n");
            sb.append("  },\n");
        }
        if (body != null) sb.append("  body: ").append(body).append(",\n");
        sb.append("});\nconsole.log(response.status);\nconsole.log(await response.text());");
        return sb.toString();
    }

    // ---- Java

    private static final Set<String> JAVA_RESTRICTED = Set.of("host", "connection", "content-length", "expect", "upgrade");

    private static String java(Spec s) {
        StringBuilder sb = new StringBuilder();
        sb.append("import java.net.URI;\nimport java.net.http.HttpClient;\nimport java.net.http.HttpRequest;\nimport java.net.http.HttpResponse;\n");
        if (s.bodyKind == BodyKind.FILE) sb.append("import java.nio.file.Path;\n");
        sb.append('\n');
        String publisher = switch (s.bodyKind) {
            case TEXT -> "HttpRequest.BodyPublishers.ofString(" + java(s.text) + ")";
            case FORM -> "HttpRequest.BodyPublishers.ofString(" + java(formEncoded(s.fields)) + ")";
            case FILE -> "HttpRequest.BodyPublishers.ofFile(Path.of(" + java(s.file) + "))";
            case MULTIPART -> {
                sb.append("// multipart/form-data: java.net.http has no form builder, the fields are:\n");
                for (KeyValue f : s.fields) sb.append("//   ").append(f.key).append(f.isFile() ? " = file " : " = ").append(f.value).append('\n');
                sb.append("// build the body with a library (e.g. Apache HttpClient MultipartEntityBuilder) or use the cURL code\n");
                yield "HttpRequest.BodyPublishers.noBody()";
            }
            default -> null;
        };
        sb.append("HttpClient client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).build();\n");
        sb.append("HttpRequest request = HttpRequest.newBuilder(URI.create(").append(java(s.url)).append("))\n");
        for (KeyValue h : s.headersWithAuth()) {
            if (JAVA_RESTRICTED.contains(h.key.toLowerCase(Locale.ROOT))) continue;
            sb.append("        .header(").append(java(h.key)).append(", ").append(java(h.value)).append(")\n");
        }
        if (publisher == null && s.method.equals("GET")) sb.append("        .GET()\n");
        else sb.append("        .method(").append(java(s.method)).append(", ").append(publisher == null ? "HttpRequest.BodyPublishers.noBody()" : publisher).append(")\n");
        sb.append("        .build();\n");
        sb.append("HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());\n");
        sb.append("System.out.println(response.statusCode());\nSystem.out.println(response.body());");
        return sb.toString();
    }

    // ---- raw HTTP

    private static String rawHttp(Spec s) {
        StringBuilder sb = new StringBuilder();
        String target = s.url;
        String host = "";
        try {
            URI u = URI.create(s.url.replace(" ", "%20").replace("{", "%7B").replace("}", "%7D"));
            host = u.getRawAuthority() == null ? "" : u.getRawAuthority();
            target = (u.getRawPath() == null || u.getRawPath().isEmpty() ? "/" : u.getRawPath()) + (u.getRawQuery() == null ? "" : "?" + u.getRawQuery());
            target = target.replace("%7B", "{").replace("%7D", "}");
        } catch (Exception ignored) {
            // unparsable URL (unresolved variables): show it as it is
        }
        sb.append(s.method).append(' ').append(target).append(" HTTP/1.1\n");
        if (!host.isEmpty()) sb.append("Host: ").append(host).append('\n');
        String boundary = "----PostFXBoundary";
        for (KeyValue h : s.headersWithAuth()) sb.append(h.key).append(": ").append(h.value).append('\n');
        String body = switch (s.bodyKind) {
            case TEXT -> s.text;
            case FORM -> formEncoded(s.fields);
            case FILE -> "<content of " + s.file + ">";
            case MULTIPART -> {
                sb.append("Content-Type: multipart/form-data; boundary=").append(boundary).append('\n');
                StringBuilder m = new StringBuilder();
                for (KeyValue f : s.fields) {
                    m.append("--").append(boundary).append('\n');
                    if (f.isFile()) {
                        String name = java.nio.file.Path.of(f.value).getFileName() == null ? f.value : java.nio.file.Path.of(f.value).getFileName().toString();
                        m.append("Content-Disposition: form-data; name=\"").append(f.key).append("\"; filename=\"").append(name).append("\"\n\n")
                                .append("<content of ").append(f.value).append(">\n");
                    } else {
                        m.append("Content-Disposition: form-data; name=\"").append(f.key).append("\"\n\n").append(f.value).append('\n');
                    }
                }
                yield m.append("--").append(boundary).append("--").toString();
            }
            default -> null;
        };
        if (body != null) sb.append('\n').append(body);
        return sb.toString().stripTrailing();
    }

    // ------------------------------------------------------------------ quoting

    private static String formEncoded(List<KeyValue> fields) {
        StringBuilder sb = new StringBuilder();
        for (KeyValue f : fields) {
            if (sb.length() > 0) sb.append('&');
            sb.append(UrlUtil.formEncode(f.key)).append('=').append(UrlUtil.formEncode(f.value == null ? "" : f.value));
        }
        return sb.toString();
    }

    /** POSIX shell single quotes. */
    static String sh(String s) {
        return "'" + (s == null ? "" : s.replace("'", "'\\''")) + "'";
    }

    /** Windows cmd: double quotes, inner quotes escaped for the C runtime argument parser. */
    static String cmd(String s) {
        return "\"" + (s == null ? "" : s.replace("\\\"", "\\\\\"").replace("\"", "\\\"")) + "\"";
    }

    /** cmd cannot continue a quoted argument on the next line: JSON is compacted, other text joined with spaces. */
    private static String oneLine(String text) {
        if (!text.contains("\n")) return text;
        var json = JsonUtil.tryParse(text);
        if (json != null && (json.isObject() || json.isArray())) return JsonUtil.toJson(json);
        return text.replaceAll("\\s*\\R\\s*", " ");
    }

    /** PowerShell single quotes. */
    static String ps(String s) {
        return "'" + (s == null ? "" : s.replace("'", "''")) + "'";
    }

    /** Double quoted string with JSON escapes: valid in Python, JavaScript and Java. */
    static String java(String s) {
        return JsonUtil.toJson(s == null ? "" : s);
    }

    private static String js(String s) {
        return java(s);
    }

    private static String py(String s) {
        return java(s);
    }

    /** Multi-line text as a readable triple quoted string when possible. */
    private static String pyText(String s) {
        if (s.contains("\n") && !s.contains("\"\"\"") && !s.contains("\\") && !s.endsWith("\"")) return "\"\"\"" + s + "\"\"\"";
        return py(s);
    }
}
