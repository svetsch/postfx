package io.postfx;

import io.postfx.engine.VariableContext;
import io.postfx.io.HttpClientCode;
import io.postfx.io.HttpClientCode.Client;
import io.postfx.io.MarkdownExporter;
import io.postfx.io.SampleWorkspace;
import io.postfx.model.Auth;
import io.postfx.model.AuthType;
import io.postfx.model.BodyMode;
import io.postfx.model.Collection;
import io.postfx.model.Environment;
import io.postfx.model.KeyValue;
import io.postfx.model.Request;
import io.postfx.model.RequestItem;
import io.postfx.model.Workspace;
import io.postfx.ui.VariableCompletion;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class HttpClientCodeTest {

    static VariableContext vars() {
        VariableContext v = new VariableContext();
        v.environment.put("baseUrl", "https://api.example.com");
        v.environment.put("user", "alice");
        v.environment.put("pwd", "s3cr'et");
        v.collection.put("id", "42");
        return v;
    }

    static Request jsonPost() {
        Request r = new Request();
        r.method = "POST";
        r.url = "{{baseUrl}}/users/:id?expand=true";
        r.pathVariables.add(new KeyValue("id", "{{id}}"));
        r.headers.add(new KeyValue("Accept", "application/json"));
        r.headers.add(new KeyValue("X-Trace", "{{missing}}"));
        r.body.mode = BodyMode.RAW;
        r.body.raw = "{\n  \"name\": \"O'Brien {{user}}\"\n}";
        return r;
    }

    static Auth basic() {
        Auth a = new Auth(AuthType.BASIC);
        a.username = "{{user}}";
        a.password = "{{pwd}}";
        return a;
    }

    @Test
    void everyClientGetsTheResolvedRequest() {
        for (Client c : Client.values()) {
            String code = HttpClientCode.generate(c, jsonPost(), basic(), vars());
            assertFalse(code.contains("{{baseUrl}}") || code.contains("{{id}}") || code.contains("{{user}}"), c + ":\n" + code);
            if (c == Client.HTTP) assertTrue(code.startsWith("POST /users/42?expand=true HTTP/1.1\nHost: api.example.com"), code);
            else assertTrue(code.contains("https://api.example.com/users/42?expand=true"), c + ":\n" + code);
            assertTrue(code.contains("alice"), c + ":\n" + code);
            assertTrue(code.contains("{{missing}}"), "unknown variables are left as they are");
        }
        HttpClientCode.Spec spec = HttpClientCode.spec(jsonPost(), basic(), vars(), false);
        assertEquals(List.of("missing"), List.copyOf(spec.unresolved));
    }

    @Test
    void quotingAndClientSpecifics() {
        String curl = HttpClientCode.generate(Client.CURL, jsonPost(), basic(), vars());
        assertTrue(curl.startsWith("curl --location --request POST 'https://api.example.com/users/42?expand=true' \\\n"), curl);
        assertTrue(curl.contains("--user 'alice:s3cr'\\''et'"), "single quotes are escaped for the shell: " + curl);
        assertTrue(curl.contains("--header 'Content-Type: application/json'"), "the body content type is added");

        String cmd = HttpClientCode.generate(Client.CURL_WINDOWS, jsonPost(), basic(), vars());
        assertTrue(cmd.contains(" ^\n  "), cmd);
        assertTrue(cmd.contains("--data-raw \"{\\\"name\\\":\\\"O'Brien alice\\\"}\""), "JSON compacted on one line for cmd: " + cmd);

        String ps = HttpClientCode.generate(Client.POWERSHELL, jsonPost(), basic(), vars());
        assertTrue(ps.contains("'Authorization' = 'Basic YWxpY2U6czNjcidldA=='"), ps);
        assertTrue(ps.contains("-Method Post") && ps.contains("-ContentType 'application/json'"), ps);
        assertFalse(ps.contains("'Content-Type' ="), "PowerShell 5 refuses Content-Type in -Headers");

        String py = HttpClientCode.generate(Client.PYTHON, jsonPost(), basic(), vars());
        assertTrue(py.contains("auth=(\"alice\", \"s3cr'et\")"), py);

        String java = HttpClientCode.generate(Client.JAVA, jsonPost(), basic(), vars());
        assertTrue(java.contains(".method(\"POST\", HttpRequest.BodyPublishers.ofString(\"{\\n  \\\"name\\\": \\\"O'Brien alice\\\"\\n}\"))"), java);

        Request form = new Request();
        form.method = "POST";
        form.url = "https://x.test/login";
        form.body.mode = BodyMode.URLENCODED;
        form.body.urlencoded.add(new KeyValue("user", "{{user}}"));
        form.body.urlencoded.add(new KeyValue("q", "a b&c"));
        assertTrue(HttpClientCode.generate(Client.WGET, form, null, vars()).contains("--body-data 'user=alice&q=a+b%26c'"));
        assertTrue(HttpClientCode.generate(Client.HTTPIE, form, null, vars()).startsWith("http --ignore-stdin --form POST 'https://x.test/login'"));

        Request upload = new Request();
        upload.method = "POST";
        upload.url = "https://x.test/upload";
        upload.body.mode = BodyMode.FORMDATA;
        KeyValue file = new KeyValue("file", "/tmp/report.pdf");
        file.type = "file";
        upload.body.formdata.add(file);
        upload.body.formdata.add(new KeyValue("title", "Q3"));
        String up = HttpClientCode.generate(Client.CURL, upload, null, vars());
        assertTrue(up.contains("--form 'file=@/tmp/report.pdf'") && up.contains("--form 'title=Q3'"), up);
        assertTrue(HttpClientCode.generate(Client.WGET, upload, null, vars()).startsWith("# Wget cannot send multipart"));

        Auth bearer = new Auth(AuthType.BEARER);
        bearer.token = "{{pwd}}";
        assertTrue(HttpClientCode.generate(Client.HTTPIE, jsonPost(), bearer, vars()).contains("'Authorization:Bearer s3cr'\\''et'"));
        HttpClientCode.Spec masked = HttpClientCode.spec(jsonPost(), bearer, vars(), true);
        assertEquals("Bearer " + HttpClientCode.MASK, masked.header("Authorization"));

        Auth oauth = new Auth(AuthType.OAUTH2);
        HttpClientCode.Spec noToken = HttpClientCode.spec(jsonPost(), oauth, vars(), false);
        assertNull(noToken.header("Authorization"));
        assertFalse(noToken.warnings.isEmpty(), "a missing OAuth token is reported");
    }

    @Test
    void testDocumentWithClientCode() {
        Workspace ws = SampleWorkspace.create();
        Collection c = ws.collections.get(0);
        Environment env = ws.environments.get(0);
        MarkdownExporter.Options o = new MarkdownExporter.Options();
        o.environment = env;
        o.globals = ws.globals;
        o.clientCode = true;
        o.client = Client.PYTHON;
        String md = MarkdownExporter.generate(c, null, o);
        assertTrue(md.contains("*Python (requests)*\n\n```python\nimport requests"), md);
        assertTrue(md.contains("url = \"https://postman-echo.com/get?search=postfx&page=1\""), "variables are replaced in the document");
        assertTrue(md.contains("auth=(\"postman\", \"" + HttpClientCode.MASK + "\")"), "literal credentials are hidden: " + md);

        o.maskSecrets = false;
        assertTrue(MarkdownExporter.generate(c, null, o).contains("auth=(\"postman\", \"password\")"), "unless asked");
    }

    @Test
    void cliCodeAndRequestSelection(@TempDir Path dir) throws Exception {
        Workspace ws = SampleWorkspace.create();
        Collection c = ws.collections.get(0);
        Path coll = dir.resolve("c.json");
        Files.writeString(coll, io.postfx.engine.JsonUtil.toPrettyJson(io.postfx.engine.JsonUtil.MAPPER.valueToTree(c)));
        RequestItem first = io.postfx.model.Items.flatten(c).get(0);

        java.io.ByteArrayOutputStream buf = new java.io.ByteArrayOutputStream();
        java.io.PrintStream old = System.out;
        System.setOut(new java.io.PrintStream(buf, true, java.nio.charset.StandardCharsets.UTF_8));
        int code;
        try {
            code = io.postfx.cli.Cli.main(new String[]{"code", coll.toString(), "--request", first.name, "--client", "httpie",
                    "--env-var", "echoUrl=https://echo.test"});
        } finally {
            System.setOut(old);
        }
        String out = buf.toString(java.nio.charset.StandardCharsets.UTF_8);
        assertEquals(0, code, out);
        assertTrue(out.contains("http --ignore-stdin GET 'https://echo.test/get?search=postfx&page=1'"), out);
        assertEquals(2, io.postfx.cli.Cli.main(new String[]{"code", coll.toString(), "--request", "nope"}));
        assertEquals(2, io.postfx.cli.Cli.main(new String[]{"code", coll.toString(), "--request", first.name, "--client", "nope"}));

        Path doc = dir.resolve("doc.md");
        assertEquals(0, io.postfx.cli.Cli.main(new String[]{"export-md", coll.toString(), "-o", doc.toString(),
                "--request", first.name, "--client", "curl"}));
        String md = Files.readString(doc);
        assertTrue(md.contains("#### TC-01 · " + first.name));
        assertFalse(md.contains("#### TC-02"), "only the chosen request");
        assertTrue(md.contains("```bash\ncurl --location"), md);
    }

    @Test
    void completionListsVariablesInScopeOrder() {
        VariableContext v = vars();
        v.globals.put("baseUrl", "https://global.example");
        v.environment.put("apiToken", "abc");
        v.environmentName = "Dev";
        List<VariableCompletion.Entry> all = VariableCompletion.entries(v, "");
        VariableCompletion.Entry base = all.stream().filter(e -> e.name().equals("baseUrl")).findFirst().orElseThrow();
        assertEquals("https://api.example.com", base.value(), "the environment wins over globals, as when sending");
        assertEquals("environment Dev", base.scope());
        assertEquals("••••••", all.stream().filter(e -> e.name().equals("apiToken")).findFirst().orElseThrow().value(), "secrets are not shown");
        assertTrue(all.indexOf(base) < all.indexOf(all.stream().filter(e -> e.scope().equals("dynamic")).findFirst().orElseThrow()),
                "workspace variables before dynamic ones");

        List<VariableCompletion.Entry> u = VariableCompletion.entries(v, "us");
        assertEquals("user", u.get(0).name(), "names starting with the text first");
        assertTrue(VariableCompletion.entries(v, "$gu").stream().anyMatch(e -> e.name().equals("$guid")));
        assertTrue(VariableCompletion.entries(v, "rl").stream().anyMatch(e -> e.name().equals("baseUrl")), "then names containing it");
        assertTrue(VariableCompletion.entries(v, "zzz").isEmpty());
    }
}
