package io.postfx;

import io.postfx.engine.HttpResult;
import io.postfx.engine.JsonUtil;
import io.postfx.io.DocumentFormat;
import io.postfx.io.MarkdownBlocks;
import io.postfx.io.MarkdownExporter;
import io.postfx.io.PlainTextWriter;
import io.postfx.io.PostmanExporter;
import io.postfx.io.PostmanImporter;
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
import io.postfx.model.ResponseExample;
import io.postfx.model.VarScope;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.w3c.dom.Document;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.*;

/** Test documents in Word and plain text, and the response examples they show. */
class DocumentFormatTest {

    /** A small API collection with a saved example, a token response and a long body. */
    static Collection bookstore() {
        Collection c = new Collection("Bookstore API");
        c.description = "Catalog and order API of the **demo** bookstore. See [the guide](https://example.com/guide).";
        c.variables.add(new KeyValue("baseUrl", "http://localhost:8080"));
        c.auth = new Auth(AuthType.BEARER);
        c.auth.token = "{{token}}";
        Folder auth = new Folder("Authentication");
        RequestItem login = new RequestItem("Log in", "POST", "{{baseUrl}}/auth/login");
        login.request.auth = new Auth(AuthType.NONE);
        login.request.body.mode = BodyMode.RAW;
        login.request.body.raw = "{\"username\":\"ada\",\"password\":\"{{password}}\"}";
        login.checks.add(new Check(CheckSource.STATUS, "", CheckOperator.EQUALS, "200"));
        login.extractors.add(new Extractor("token", ExtractSource.JSON_PATH, "$.access_token", VarScope.ENVIRONMENT));
        auth.items.add(login);
        Folder orders = new Folder("Orders");
        RequestItem create = new RequestItem("Create order", "POST", "{{baseUrl}}/orders");
        create.description = "Creates an order. Values such as $.orders[*].id and regexes like ^/orders/ord_\\w+$ stay literal.";
        create.checks.add(new Check(CheckSource.STATUS, "", CheckOperator.EQUALS, "201"));
        create.checks.add(new Check(CheckSource.HEADER, "Location", CheckOperator.MATCHES, "^/orders/ord_\\w+$"));
        create.checks.add(new Check(CheckSource.JSON_PATH, "$.items[*].bookId", CheckOperator.CONTAINS, "101"));
        create.testScript = "pm.test('total is right', () => pm.expect(1).to.eql(1));";
        ResponseExample created = new ResponseExample("Order created", 201, "Created", "{\"id\":\"ord_7Q2XK9\",\"status\":\"pending\",\"total\":79.8}");
        created.headers.add(new KeyValue("Content-Type", "application/json"));
        created.headers.add(new KeyValue("Location", "/orders/ord_7Q2XK9"));
        create.examples.add(created);
        orders.items.add(create);
        RequestItem list = new RequestItem("List orders", "GET", "{{baseUrl}}/orders?limit=100");
        orders.items.add(list);
        RequestItem invoice = new RequestItem("Invoice", "GET", "{{baseUrl}}/orders/1/invoice");
        orders.items.add(invoice);
        c.items.add(auth);
        c.items.add(orders);
        return c;
    }

    static Map<String, HttpResult> lastResponses(Collection c) {
        Map<String, HttpResult> m = new HashMap<>();
        RequestItem login = (RequestItem) ((Folder) c.items.get(0)).items.get(0);
        m.put(login.id, response(200, "application/json",
                "{\"access_token\":\"eyJhbGciOiJIUzI1NiJ9.secret.sig\",\"token_type\":\"Bearer\",\"expires_in\":3600,\"user\":{\"password\":\"x\"}}"));
        RequestItem list = (RequestItem) ((Folder) c.items.get(1)).items.get(1);
        StringBuilder many = new StringBuilder("[");
        for (int i = 0; i < 100; i++) many.append(i == 0 ? "" : ",").append("{\"id\":").append(i).append('}');
        m.put(list.id, response(200, "application/json", many.append(']').toString()));
        RequestItem invoice = (RequestItem) ((Folder) c.items.get(1)).items.get(2);
        HttpResult pdf = response(200, "application/pdf", "");
        pdf.bodyBytes = "%PDF-1.7 ...".getBytes(StandardCharsets.ISO_8859_1);
        m.put(invoice.id, pdf);
        return m;
    }

    static HttpResult response(int status, String contentType, String body) {
        HttpResult r = new HttpResult();
        r.status = status;
        r.statusText = HttpResult.reasonPhrase(status);
        r.headers.add(new KeyValue("Content-Type", contentType));
        r.body = body;
        r.bodyBytes = body.getBytes(StandardCharsets.UTF_8);
        return r;
    }

    static MarkdownExporter.Options options(Collection c) {
        MarkdownExporter.Options o = new MarkdownExporter.Options();
        Environment env = new Environment("Local");
        KeyValue pw = new KeyValue("password", "correct-horse");
        pw.type = "secret";
        env.values.add(pw);
        o.environment = env;
        o.lastResponses = lastResponses(c);
        return o;
    }

    @Test
    void responseExamplesInTheDocument() {
        Collection c = bookstore();
        String md = MarkdownExporter.generate(c, null, options(c));
        assertTrue(md.contains("**Response example: Order created**"), md);
        assertTrue(md.contains("Status `201 Created` · Content-Type `application/json`"), md);
        assertTrue(md.contains("\"status\" : \"pending\""), "saved bodies are pretty printed");
        assertTrue(md.contains("**Last response received**"), "without a saved example, the last response");
        assertTrue(md.contains("\"access_token\" : \"••••••\""), "tokens are hidden");
        assertTrue(md.contains("\"password\" : \"••••••\""), "passwords are hidden");
        assertTrue(md.contains("\"token_type\" : \"Bearer\""), "token_type is not a secret");
        assertFalse(md.contains("secret.sig"));
        assertTrue(md.contains("_Shortened: "), "long bodies are cut");
        assertTrue(md.contains("_Binary content (application/pdf"), "binary bodies are not printed");

        MarkdownExporter.Options o = options(c);
        o.maskSecrets = false;
        assertTrue(MarkdownExporter.generate(c, null, o).contains("secret.sig"), "secrets shown when asked");
        o.responseExamples = false;
        String none = MarkdownExporter.generate(c, null, o);
        assertFalse(none.contains("Response example") || none.contains("Last response"), "the section can be left out");
    }

    @Test
    void wordDocument(@TempDir Path dir) throws Exception {
        Collection c = bookstore();
        String md = MarkdownExporter.generate(c, null, options(c));
        byte[] docx = DocumentFormat.WORD.render(md, "Bookstore API - test document");
        Map<String, String> parts = unzip(docx);
        for (String part : List.of("[Content_Types].xml", "_rels/.rels", "word/document.xml", "word/styles.xml", "word/settings.xml",
                "word/footer1.xml", "word/_rels/document.xml.rels", "docProps/core.xml", "docProps/app.xml")) {
            assertTrue(parts.containsKey(part), part);
            parse(parts.get(part)); // well-formed XML
        }
        String doc = parts.get("word/document.xml");
        assertTrue(doc.contains("<w:pStyle w:val=\"Title\"/>"));
        assertTrue(doc.contains("<w:pStyle w:val=\"Heading3\"/>"), "test cases are headings");
        assertTrue(doc.contains("<w:tblHeader/>"), "table headers repeat on each page");
        assertTrue(doc.contains("<w:pStyle w:val=\"CodeBlock\"/>"));
        assertTrue(doc.contains("w:name=\"_htc_01__log_in\""), "test cases are bookmarked");
        assertTrue(doc.contains("<w:hyperlink w:anchor=\"_htc_01__log_in\""), "the summary links to them");
        assertTrue(doc.contains("☐"), "check boxes");
        assertTrue(doc.contains("$.items[*].bookId") && doc.contains("^/orders/ord_\\w+$"), "no markup taken from check text");
        assertTrue(doc.contains("Order created"));
        assertTrue(parts.get("word/_rels/document.xml.rels").contains("Target=\"https://example.com/guide\" TargetMode=\"External\""));
        assertTrue(parts.get("docProps/core.xml").contains("<dc:title>Bookstore API - test document</dc:title>"));
        assertFalse(doc.contains("**"), "no Markdown left");
        if (Boolean.getBoolean("postfx.docCheck")) write(md, Path.of("target/doc-check"));
        Files.write(dir.resolve("doc.docx"), docx);
    }

    @Test
    void plainText() {
        Collection c = bookstore();
        String txt = PlainTextWriter.fromMarkdown(MarkdownExporter.generate(c, null, options(c)));
        assertTrue(txt.startsWith("Test document: Bookstore API\n============================\n"), txt.substring(0, 80));
        assertTrue(txt.contains("Summary\n-------\n"));
        assertTrue(txt.contains("TC-02 · Create order\n...................."), txt);
        assertTrue(txt.contains("+====="), "table header line");
        assertTrue(txt.contains("| ID    | Test case"), txt);
        assertTrue(txt.contains("[ ] Status code equals 201"), "check boxes");
        assertTrue(txt.contains("    {\n      \"id\" : \"ord_7Q2XK9\","), "code is indented");
        assertFalse(txt.contains("**") || txt.contains("```") || txt.contains("<details>"), "no Markdown left");
        for (String line : txt.split("\n")) {
            if (!line.startsWith("    ") && !line.startsWith("|") && !line.startsWith("+")) {
                assertTrue(line.codePointCount(0, line.length()) <= 100, "wrapped: " + line);
            }
        }
    }

    @Test
    void inlineMarkdown() {
        List<MarkdownBlocks.Run> runs = MarkdownBlocks.inline("A **bold** and _italic_ `code` [TC-01](#tc-01) a_b_c $.x[*].y 2 * 3 \\| &lt;tag&gt;");
        assertEquals("A bold and italic code TC-01 a_b_c $.x[*].y 2 * 3 | <tag>", runs.stream().map(MarkdownBlocks.Run::text).reduce("", String::concat));
        assertTrue(runs.stream().anyMatch(r -> r.bold() && r.text().equals("bold")));
        assertTrue(runs.stream().anyMatch(r -> r.italic() && r.text().equals("italic")));
        assertTrue(runs.stream().anyMatch(r -> r.code() && r.text().equals("code")));
        assertTrue(runs.stream().anyMatch(r -> "#tc-01".equals(r.link()) && r.text().equals("TC-01")));
        assertEquals(List.of("a", "b | c", "d\\e"), MarkdownBlocks.cells("| a | b \\| c | d\\\\e |"));
        List<MarkdownBlocks.Block> blocks = MarkdownBlocks.parse("# T\n\ntext  \nnext\n\n| A | B |\n|---|---:|\n| 1 | 2 |\n\n```json\n{}\n```\n- [ ] one\n- two\n");
        assertEquals(5, blocks.size(), blocks.toString());
        assertEquals(new MarkdownBlocks.Paragraph("text\nnext"), blocks.get(1), "hard line break");
        MarkdownBlocks.Table t = (MarkdownBlocks.Table) blocks.get(2);
        assertEquals(List.of('L', 'R'), t.align());
        assertEquals(new MarkdownBlocks.Code("json", "{}"), blocks.get(3));
        assertEquals("[ ]", ((MarkdownBlocks.ListBlock) blocks.get(4)).items().get(0).marker());
    }

    @Test
    void examplesSurvivePostmanAndPostFxFiles() throws Exception {
        Collection c = bookstore();
        Collection back = PostmanImporter.importCollection(PostmanExporter.exportCollection(c), new java.util.ArrayList<>());
        ResponseExample x = ((RequestItem) ((Folder) back.items.get(1)).items.get(0)).examples.get(0);
        assertEquals("Order created", x.name);
        assertEquals(201, x.status);
        assertEquals("Created", x.statusText);
        assertEquals("application/json", x.contentType());
        assertTrue(x.headers.stream().anyMatch(h -> h.key.equals("Location")));
        assertTrue(x.body.contains("ord_7Q2XK9"));

        Collection copy = JsonUtil.MAPPER.readValue(JsonUtil.toJson(JsonUtil.MAPPER.valueToTree(c)), Collection.class);
        assertEquals("Order created", ((RequestItem) ((Folder) copy.items.get(1)).items.get(0)).examples.get(0).name);
    }

    @Test
    void openApiResponsesBecomeExamples() throws Exception {
        String spec = """
                openapi: 3.0.0
                info: {title: Shop, version: "1"}
                paths:
                  /orders/{id}:
                    get:
                      operationId: getOrder
                      parameters: [{name: id, in: path, required: true, schema: {type: string}}]
                      responses:
                        "200":
                          description: The order
                          content:
                            application/json:
                              example: {id: "o1", status: paid}
                        "404":
                          description: Not found
                          content:
                            application/json:
                              schema: {type: object, properties: {error: {type: string, example: not_found}}}
                """;
        Collection c = io.postfx.io.OpenApiImporter.importSpec(new com.fasterxml.jackson.databind.ObjectMapper(new com.fasterxml.jackson.dataformat.yaml.YAMLFactory()).readTree(spec), new java.util.ArrayList<>());
        RequestItem r = io.postfx.model.Items.flatten(c).get(0);
        assertEquals(2, r.examples.size(), r.examples.toString());
        assertEquals("The order", r.examples.get(0).name);
        assertEquals(200, r.examples.get(0).status);
        assertTrue(r.examples.get(0).body.contains("\"paid\""));
        assertEquals(404, r.examples.get(1).status);
        assertTrue(r.examples.get(1).body.contains("not_found"), r.examples.get(1).body);
    }

    @Test
    void commandLineFormats(@TempDir Path dir) throws Exception {
        Path coll = dir.resolve("c.json");
        Files.writeString(coll, JsonUtil.toJson(PostmanExporter.exportCollection(bookstore())));
        Path docx = dir.resolve("doc.docx");
        assertEquals(0, io.postfx.cli.Cli.main(new String[]{"export-doc", coll.toString(), "-o", docx.toString()}));
        assertTrue(unzip(Files.readAllBytes(docx)).containsKey("word/document.xml"), "Word by the extension");
        Path txt = dir.resolve("doc.out");
        assertEquals(0, io.postfx.cli.Cli.main(new String[]{"export-md", coll.toString(), "-o", txt.toString(), "--format", "txt"}));
        assertTrue(Files.readString(txt).startsWith("Test document: Bookstore API\n===="));
        assertEquals(2, io.postfx.cli.Cli.main(new String[]{"export-doc", coll.toString(), "-o", txt.toString(), "--format", "pdf"}));
        Path md = dir.resolve("doc.md");
        assertEquals(0, io.postfx.cli.Cli.main(new String[]{"export-doc", coll.toString(), "-o", md.toString(), "--sections", "examples"}));
        assertTrue(Files.readString(md).contains("**Response example: Order created**"));
    }

    // ------------------------------------------------------------------ helpers

    static Map<String, String> unzip(byte[] zip) throws Exception {
        Map<String, String> out = new HashMap<>();
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip))) {
            for (ZipEntry e; (e = in.getNextEntry()) != null; ) out.put(e.getName(), new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
        return out;
    }

    static Document parse(String xml) throws Exception {
        DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
        f.setNamespaceAware(true);
        return f.newDocumentBuilder().parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
    }

    /** Sample files to open by hand (-Dpostfx.docCheck=true). */
    static void write(String md, Path dir) throws Exception {
        Files.createDirectories(dir);
        for (DocumentFormat f : DocumentFormat.values()) Files.write(dir.resolve("bookstore." + f.extension), f.render(md, "Bookstore API - test document"));
    }
}
