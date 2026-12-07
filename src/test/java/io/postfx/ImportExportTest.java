package io.postfx;

import com.fasterxml.jackson.databind.JsonNode;
import io.postfx.engine.CollectionRunner;
import io.postfx.engine.ExecutionResult;
import io.postfx.engine.HttpEngine;
import io.postfx.engine.JsonUtil;
import io.postfx.engine.RequestExecutor;
import io.postfx.engine.RunOptions;
import io.postfx.engine.RunReport;
import io.postfx.engine.VariableContext;
import io.postfx.io.ChecksCodec;
import io.postfx.io.CurlCodec;
import io.postfx.io.DataFileReader;
import io.postfx.io.ImportResult;
import io.postfx.io.Importer;
import io.postfx.io.JavaTestExporter;
import io.postfx.io.PostmanExporter;
import io.postfx.io.SampleWorkspace;
import io.postfx.model.AuthType;
import io.postfx.model.BodyMode;
import io.postfx.model.CheckOperator;
import io.postfx.model.CheckSource;
import io.postfx.model.Collection;
import io.postfx.model.Folder;
import io.postfx.model.Items;
import io.postfx.model.RequestItem;
import io.postfx.model.Settings;
import io.postfx.model.Workspace;
import io.postfx.script.ScriptExecutor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ImportExportTest {

    static final String POSTMAN = """
            {
              "info": {"_postman_id": "1", "name": "Demo", "schema": "https://schema.getpostman.com/json/collection/v2.1.0/collection.json"},
              "auth": {"type": "bearer", "bearer": [{"key": "token", "value": "{{token}}", "type": "string"}]},
              "variable": [{"key": "baseUrl", "value": "http://localhost"}],
              "item": [
                {"name": "Users", "item": [
                  {"name": "Get user", "event": [{"listen": "test", "script": {"exec": ["pm.test('ok', () => pm.response.to.have.status(200));"], "type": "text/javascript"}}],
                   "request": {"method": "GET", "header": [{"key": "Accept", "value": "application/json"}, {"key": "X-Off", "value": "1", "disabled": true}],
                     "url": {"raw": "{{baseUrl}}/users/:id?expand=true", "host": ["{{baseUrl}}"], "path": ["users", ":id"],
                             "query": [{"key": "expand", "value": "true"}, {"key": "debug", "value": "1", "disabled": true}],
                             "variable": [{"key": "id", "value": "42"}]}}}
                ]},
                {"name": "Login", "request": {"auth": {"type": "noauth"}, "method": "POST",
                   "body": {"mode": "raw", "raw": "{\\"u\\":1}", "options": {"raw": {"language": "json"}}}, "url": "{{baseUrl}}/login"}},
                {"name": "Upload", "request": {"method": "POST", "body": {"mode": "formdata", "formdata": [
                   {"key": "f", "type": "file", "src": "/tmp/a.txt"}, {"key": "t", "value": "x", "type": "text"}]}, "url": "{{baseUrl}}/up"}}
              ]
            }""";

    @Test
    void postmanRoundTripKeepsChecksAndExtractors() {
        ImportResult r = Importer.importText(POSTMAN, null);
        assertEquals("Postman collection", r.format);
        Collection c = r.collections.get(0);
        assertEquals(AuthType.BEARER, c.auth.type);
        assertEquals("{{token}}", c.auth.token);
        RequestItem get = (RequestItem) ((Folder) c.items.get(0)).items.get(0);
        assertEquals("{{baseUrl}}/users/:id?expand=true", get.request.url);
        assertEquals("debug", get.request.disabledParams.get(0).key);
        assertEquals("42", get.request.pathVariables.get(0).value);
        assertFalse(get.request.headers.get(1).enabled);
        assertEquals(AuthType.INHERIT, get.request.auth.type);
        RequestItem login = (RequestItem) c.items.get(1);
        assertEquals(AuthType.NONE, login.request.auth.type);
        assertEquals(BodyMode.RAW, login.request.body.mode);
        RequestItem upload = (RequestItem) c.items.get(2);
        assertTrue(upload.request.body.formdata.get(0).isFile());

        // add declarative checks and export to Postman
        get.checks.add(new io.postfx.model.Check(CheckSource.JSON_PATH, "name", CheckOperator.EQUALS, "Ada"));
        get.extractors.add(new io.postfx.model.Extractor("name", io.postfx.model.ExtractSource.JSON_PATH, "name", io.postfx.model.VarScope.ENVIRONMENT));
        JsonNode exported = PostmanExporter.exportCollection(c);
        String text = JsonUtil.toPrettyJson(exported);
        assertTrue(text.contains("__pfx.check"));

        Collection back = Importer.importText(text, null).collections.get(0);
        RequestItem get2 = (RequestItem) ((Folder) back.items.get(0)).items.get(0);
        assertEquals(1, get2.checks.size());
        assertEquals(1, get2.extractors.size());
        assertEquals("pm.test('ok', () => pm.response.to.have.status(200));", get2.testScript);
        assertEquals("42", get2.request.pathVariables.get(0).value);
        assertEquals("debug", get2.request.disabledParams.get(0).key);
    }

    @Test
    void generatedPostmanCheckScriptsRunInTheSandbox() throws Exception {
        try (TestServer server = new TestServer(); ScriptExecutor scripts = new ScriptExecutor()) {
            RequestItem item = new RequestItem("Me", "GET", server.url() + "/items");
            item.checks.add(new io.postfx.model.Check(CheckSource.JSON_PATH, "$[1].name", CheckOperator.EQUALS, "b"));
            item.checks.add(new io.postfx.model.Check(CheckSource.JSON_PATH, "$[*].id", CheckOperator.CONTAINS, "2"));
            item.checks.add(new io.postfx.model.Check(CheckSource.STATUS, "", CheckOperator.EQUALS, "500"));
            item.extractors.add(new io.postfx.model.Extractor("firstId", io.postfx.model.ExtractSource.JSON_PATH, "$[0].id", io.postfx.model.VarScope.ENVIRONMENT));
            // emulate Postman: the generated script replaces the declarative checks
            RequestItem asPostman = new RequestItem("Me", "GET", item.request.url);
            asPostman.testScript = ChecksCodec.testScriptForExport(item);
            VariableContext vars = new VariableContext();
            ExecutionResult r = new RequestExecutor(new HttpEngine(), scripts).execute(asPostman, null, vars, new Settings(), 0, 1);
            assertTrue(r.errors.isEmpty(), r.errors.toString());
            assertEquals(3, r.tests.size());
            assertTrue(r.tests.get(0).passed, r.tests.get(0).error);
            assertTrue(r.tests.get(1).passed, r.tests.get(1).error);
            assertFalse(r.tests.get(2).passed);
            assertEquals("Error: expected '200' to equal '500'", r.tests.get(2).error);
            assertEquals("1", vars.environment.get("firstId"));
        }
    }

    static final String OPENAPI = """
            openapi: 3.0.1
            info: {title: Pet Store, version: "1.0"}
            servers: [{url: "https://{env}.example.com/v1", variables: {env: {default: api}}}]
            security: [{bearer: []}]
            components:
              securitySchemes:
                bearer: {type: http, scheme: bearer}
                key: {type: apiKey, in: header, name: X-Key}
              schemas:
                Pet:
                  type: object
                  required: [name]
                  properties:
                    id: {type: integer, readOnly: true}
                    name: {type: string, example: Rex}
                    tags: {type: array, items: {type: string}}
                    owner: {$ref: '#/components/schemas/Owner'}
                Owner:
                  type: object
                  properties:
                    email: {type: string, format: email}
                    pets: {type: array, items: {$ref: '#/components/schemas/Pet'}}
            paths:
              /pets:
                get:
                  tags: [pets]
                  summary: List pets
                  parameters:
                    - {name: limit, in: query, required: true, schema: {type: integer, default: 10}}
                    - {name: q, in: query, schema: {type: string}}
                  responses:
                    '200':
                      description: ok
                      content:
                        application/json:
                          schema: {type: array, items: {$ref: '#/components/schemas/Pet'}}
                post:
                  tags: [pets]
                  operationId: createPet
                  security: [{key: []}]
                  requestBody:
                    content:
                      application/json:
                        schema: {$ref: '#/components/schemas/Pet'}
                  responses:
                    '201': {description: created}
              /pets/{petId}:
                parameters:
                  - {name: petId, in: path, required: true, schema: {type: string}, example: "abc"}
                delete:
                  security: []
                  responses:
                    '204': {description: deleted}
            """;

    @Test
    void openApiImport() {
        ImportResult r = Importer.importText(OPENAPI, null);
        assertEquals("OpenAPI 3.0.1", r.format);
        Collection c = r.collections.get(0);
        assertEquals("Pet Store", c.name);
        assertEquals("https://api.example.com/v1", c.variables.get(0).value);
        assertEquals(AuthType.BEARER, c.auth.type);
        Folder pets = (Folder) c.items.get(0);
        assertEquals("pets", pets.name);
        RequestItem list = (RequestItem) pets.items.get(0);
        assertEquals("List pets", list.name);
        assertEquals("{{baseUrl}}/pets?limit=10", list.request.url);
        assertEquals("q", list.request.disabledParams.get(0).key);
        assertEquals("200", list.checks.get(0).expected);
        assertTrue(list.testScript.contains("jsonSchema"));
        RequestItem create = (RequestItem) pets.items.get(1);
        assertEquals("createPet", create.name);
        assertEquals(AuthType.APIKEY, create.request.auth.type);
        JsonNode body = JsonUtil.tryParse(create.request.body.raw);
        assertEquals("Rex", body.get("name").asText());
        assertFalse(body.has("id"), "readOnly properties are not part of request examples");
        assertEquals("user@example.com", body.get("owner").get("email").asText());
        RequestItem delete = (RequestItem) c.items.get(1);
        assertEquals("{{baseUrl}}/pets/:petId", delete.request.url);
        assertEquals("abc", delete.request.pathVariables.get(0).value);
        assertEquals(AuthType.NONE, delete.request.auth.type);
    }

    @Test
    void swagger2Import() {
        String spec = """
                {"swagger": "2.0", "info": {"title": "Old API", "version": "1"}, "host": "old.example.com", "basePath": "/api", "schemes": ["http"],
                 "paths": {"/login": {"post": {"consumes": ["application/x-www-form-urlencoded"],
                    "parameters": [{"name": "user", "in": "formData", "type": "string", "required": true}],
                    "responses": {"200": {"description": "ok"}}}}}}""";
        Collection c = Importer.importText(spec, null).collections.get(0);
        assertEquals("http://old.example.com/api", c.variables.get(0).value);
        RequestItem login = (RequestItem) c.items.get(0);
        assertEquals(BodyMode.URLENCODED, login.request.body.mode);
        assertEquals("user", login.request.body.urlencoded.get(0).key);
    }

    @Test
    void curlImportAndExport() {
        RequestItem r = CurlCodec.parse("""
                curl -X POST 'https://api.example.com/v1/items?x=1' \\
                  -H 'Content-Type: application/json' -H "X-Token: a b" \\
                  --data-raw '{"name":"it''s"}' -u admin:pw""");
        assertEquals("POST", r.request.method);
        assertEquals("https://api.example.com/v1/items?x=1", r.request.url);
        assertEquals(2, r.request.headers.size());
        assertEquals("a b", r.request.headers.get(1).value);
        assertEquals(BodyMode.RAW, r.request.body.mode);
        assertEquals(AuthType.BASIC, r.request.auth.type);
        assertEquals("pw", r.request.auth.password);

        RequestItem form = CurlCodec.parse("curl https://x.io/f -F 'file=@/tmp/a.png' -F name=bob");
        assertEquals("POST", form.request.method);
        assertTrue(form.request.body.formdata.get(0).isFile());

        RequestItem enc = CurlCodec.parse("curl https://x.io/f -d 'a=1&b=two%20words'");
        assertEquals(BodyMode.URLENCODED, enc.request.body.mode);
        assertEquals("two words", enc.request.body.urlencoded.get(1).value);

        String curl = CurlCodec.toCurl(r.request, r.request.auth, new VariableContext());
        RequestItem again = CurlCodec.parse(curl);
        assertEquals(r.request.url, again.request.url);
        assertEquals(r.request.method, again.request.method);
    }

    @Test
    void harAndInsomniaImport() {
        String har = """
                {"log": {"creator": {"name": "Chrome"}, "entries": [{"request": {"method": "GET", "url": "https://a.io/x?y=1",
                  "headers": [{"name": ":authority", "value": "a.io"}, {"name": "Accept", "value": "*/*"}]}, "response": {"status": 200}}]}}""";
        ImportResult r = Importer.importText(har, "rec");
        assertEquals("HAR", r.format);
        RequestItem item = (RequestItem) r.collections.get(0).items.get(0);
        assertEquals(1, item.request.headers.size());
        assertEquals("200", item.checks.get(0).expected);

        String insomnia = """
                {"_type": "export", "__export_format": 4, "resources": [
                  {"_id": "wrk_1", "_type": "workspace", "name": "Ins"},
                  {"_id": "fld_1", "_type": "request_group", "parentId": "wrk_1", "name": "F"},
                  {"_id": "req_1", "_type": "request", "parentId": "fld_1", "name": "R", "method": "GET", "url": "{{ _.base }}/x",
                   "headers": [], "body": {}, "authentication": {"type": "bearer", "token": "{{ _.tok }}"}},
                  {"_id": "env_1", "_type": "environment", "parentId": "wrk_1", "name": "Base", "data": {"base": "https://i.io"}}]}""";
        r = Importer.importText(insomnia, null);
        assertEquals("Insomnia export", r.format);
        RequestItem ir = (RequestItem) ((Folder) r.collections.get(0).items.get(0)).items.get(0);
        assertEquals("{{base}}/x", ir.request.url);
        assertEquals("{{tok}}", ir.request.auth.token);
        assertEquals("https://i.io", r.environments.get(0).values.get(0).value);
    }

    @Test
    void importedEnvironmentMergesIntoTheOneWithTheSameName() throws Exception {
        io.postfx.model.Environment dev = new io.postfx.model.Environment("Dev");
        dev.values.add(new io.postfx.model.KeyValue("baseUrl", "http://old"));
        dev.values.add(new io.postfx.model.KeyValue("token", "kept-secret"));
        dev.values.add(new io.postfx.model.KeyValue("localOnly", "x"));
        io.postfx.model.Environment prod = new io.postfx.model.Environment("Prod");
        List<io.postfx.model.Environment> existing = new java.util.ArrayList<>(List.of(dev, prod));

        ImportResult r = Importer.importText("""
                {"name": " dev ", "values": [{"key": "baseUrl", "value": "http://new", "enabled": true},
                  {"key": "token", "value": "", "enabled": true}, {"key": "userId", "value": "7", "enabled": true}],
                 "_postman_variable_scope": "environment"}""", null);
        r.mergedEnvironments.addAll(io.postfx.io.EnvironmentMerge.merge(existing, r.environments));

        assertTrue(r.environments.isEmpty(), "nothing left to add");
        assertEquals(2, existing.size());
        assertEquals(List.of("baseUrl=http://new", "token=kept-secret", "localOnly=x", "userId=7"),
                dev.values.stream().map(Object::toString).toList());
        assertTrue(r.summary().contains("merged into environment Dev (1 new, 1 updated)"), r.summary());

        // another name, or the same environment exported from this workspace (same id under a new name)
        io.postfx.model.Environment staging = new io.postfx.model.Environment("Staging");
        io.postfx.model.Environment renamed = new io.postfx.model.Environment("Production");
        renamed.id = prod.id;
        renamed.values.add(new io.postfx.model.KeyValue("baseUrl", "https://prod"));
        List<io.postfx.model.Environment> incoming = new java.util.ArrayList<>(List.of(staging, renamed));
        var merged = io.postfx.io.EnvironmentMerge.merge(existing, incoming);
        assertEquals(List.of(staging), incoming);
        assertEquals(1, merged.size());
        assertEquals("https://prod", prod.values.get(0).value);
    }

    @Test
    void importedCollectionMergesIntoTheOneWithTheSameName() {
        Collection local = new Collection("Shop API");
        local.variables.add(new io.postfx.model.KeyValue("baseUrl", "http://localhost:8080"));
        Folder orders = new Folder("Orders");
        RequestItem create = new RequestItem("Create order", "POST", "{{baseUrl}}/orders");
        create.request.headers.add(new io.postfx.model.KeyValue("X-Trace", "on"));
        create.checks.add(new io.postfx.model.Check(CheckSource.STATUS, "", CheckOperator.EQUALS, "201"));
        create.examples.add(new io.postfx.model.ResponseExample("Created", 201, "Created", "{}"));
        RequestItem mine = new RequestItem("My own request", "GET", "{{baseUrl}}/health");
        RequestItem list = new RequestItem("List orders", "GET", "{{baseUrl}}/orders");
        orders.items.addAll(List.of(create, list, mine));
        local.items.add(orders);

        Collection in = new Collection("shop api");
        in.variables.add(new io.postfx.model.KeyValue("baseUrl", ""));
        in.variables.add(new io.postfx.model.KeyValue("version", "2"));
        Folder inOrders = new Folder("orders");
        RequestItem inCreate = new RequestItem("Create order", "POST", "{{baseUrl}}/v2/orders");
        inCreate.request.headers.add(new io.postfx.model.KeyValue("Content-Type", "application/json"));
        inCreate.request.body.mode = BodyMode.RAW;
        inCreate.request.body.raw = "{\"bookId\": 1}";
        inCreate.examples.add(new io.postfx.model.ResponseExample("Out of stock", 409, "Conflict", "{}"));
        RequestItem renamed = new RequestItem("Get all orders", "GET", "{{baseUrl}}/orders"); // same method and URL
        renamed.description = "Lists the orders.";
        RequestItem cancel = new RequestItem("Cancel order", "DELETE", "{{baseUrl}}/orders/:id");
        inOrders.items.addAll(List.of(inCreate, renamed, cancel));
        Folder books = new Folder("Books");
        books.items.add(new RequestItem("List books", "GET", "{{baseUrl}}/books"));
        in.items.addAll(List.of(inOrders, books));

        Collection other = new Collection("Other");
        assertSame(local, io.postfx.io.CollectionMerge.find(List.of(other, local), in));
        assertNull(io.postfx.io.CollectionMerge.find(List.of(other), in));

        var merged = io.postfx.io.CollectionMerge.merge(local, in, List.of(other, local));
        assertEquals("Shop API (2 new requests, 2 updated)", merged.toString());
        assertEquals(List.of("baseUrl=http://localhost:8080", "version=2"), local.variables.stream().map(Object::toString).toList());
        assertEquals(List.of("Orders", "Books"), local.items.stream().map(i -> i.name).toList());
        assertEquals(List.of("Create order", "List orders", "My own request", "Cancel order"), orders.items.stream().map(i -> i.name).toList());
        assertEquals("{{baseUrl}}/v2/orders", create.request.url);
        assertEquals(List.of("X-Trace", "Content-Type"), create.request.headers.stream().map(h -> h.key).toList());
        assertEquals(BodyMode.RAW, create.request.body.mode);
        assertEquals(1, create.checks.size(), "local checks kept");
        assertEquals(List.of("Created", "Out of stock"), create.examples.stream().map(x -> x.name).toList());
        assertEquals("Lists the orders.", list.description);
        assertEquals("{{baseUrl}}/health", mine.request.url);
    }

    @Test
    void environmentsAndDataFiles(@TempDir Path dir) throws Exception {
        ImportResult r = Importer.importText("""
                {"name": "Dev", "values": [{"key": "a", "value": "1", "enabled": true}, {"key": "b", "value": "2", "enabled": false}],
                 "_postman_variable_scope": "environment"}""", null);
        assertEquals("Dev", r.environments.get(0).name);
        assertFalse(r.environments.get(0).values.get(1).enabled);

        Path csv = dir.resolve("data.csv");
        Files.writeString(csv, "user,comment\nada,\"hello, \"\"world\"\"\"\nbob,\"multi\nline\"\n");
        List<java.util.Map<String, String>> rows = DataFileReader.read(csv);
        assertEquals(2, rows.size());
        assertEquals("hello, \"world\"", rows.get(0).get("comment"));
        assertEquals("multi\nline", rows.get(1).get("comment"));
    }

    @Test
    void javaExportGeneratesCompilableTests(@TempDir Path dir) throws Exception {
        Collection c = SampleWorkspace.examples();
        Folder scripts = (Folder) c.items.get(2);
        RequestItem tour = (RequestItem) scripts.items.get(1);
        JavaTestExporter.Options o = new JavaTestExporter.Options();
        o.environment = SampleWorkspace.create().environments.get(0);
        String code = JavaTestExporter.generate(c, null, o);
        assertTrue(code.contains("class PostFXExamplesTest"));
        assertTrue(code.contains("@Order(1)"));
        assertTrue(code.contains("vars.put(\"userId\", text(json(response, \"[0].id\")));"), code);
        assertTrue(code.contains("assertEquals(200, response.statusCode(), \"Status and headers\");"), code);
        assertTrue(code.contains("vars.put(\"companyName\", text(json(response, \"company.name\")));"), code);
        assertTrue(code.contains(".auth().preemptive().basic(\"postman\", \"password\")"));
        Path file = JavaTestExporter.writeMavenProject(dir, c, null, o);
        assertTrue(Files.exists(dir.resolve("pom.xml")));
        assertTrue(Files.readString(file).contains("package com.example.api;"));
        assertNotNull(tour);
    }

    @Test
    void javaExportTranslatesChainsAndRootPaths() {
        Collection c = new Collection("Chains");
        RequestItem r = new RequestItem("R", "GET", "{{base}}/users");
        r.checks.add(new io.postfx.model.Check(CheckSource.JSON_PATH, "$.length", CheckOperator.GREATER_OR_EQUAL, "5"));
        r.testScript = """
                const user = pm.response.json();
                pm.test("chain", () => {
                    pm.expect(user.name).to.be.a("string").and.not.be.empty; // trailing comment
                    pm.expect(pm.response.responseTime).to.be.below(Number(pm.variables.get("max")));
                    pm.expect(user.tags).to.have.lengthOf(2);
                });
                pm.environment.set("id", user.id);
                """;
        c.items.add(r);
        String code = JavaTestExporter.generate(c, null, new JavaTestExporter.Options());
        assertTrue(code.contains("json(response, \"size()\")"), code);
        assertTrue(code.contains("assertEquals(\"string\", typeOf(json(response, \"name\")), \"chain\");"), code);
        assertTrue(code.contains("assertFalse(isEmpty(json(response, \"name\")), \"chain\");"), code);
        assertTrue(code.contains("assertTrue(num(response.time()) < num(vars.get(\"max\")), \"chain\");"), code);
        assertTrue(code.contains("assertEquals(2, size(json(response, \"tags\")), \"chain\");"), code);
        assertTrue(code.contains("vars.put(\"id\", text(json(response, \"id\")));"), code);
        assertTrue(code.contains("// trailing comment"), code);
        assertFalse(code.contains("TODO"), code);
    }

    @Test
    void sampleWorkspaceSerializes() {
        Workspace ws = SampleWorkspace.create();
        String json = JsonUtil.toPrettyJson(ws);
        Workspace back = JsonUtil.fromJson(json, Workspace.class);
        assertEquals(Items.flatten(ws.collections.get(0)).size(), Items.flatten(back.collections.get(0)).size());
        assertInstanceOf(Folder.class, back.collections.get(0).items.get(0));
    }

    @Test
    void cliRunnerOnLocalServer(@TempDir Path dir) throws Exception {
        try (TestServer server = new TestServer()) {
            Path coll = dir.resolve("c.json");
            String spec = POSTMAN.replace("http://localhost", server.url());
            Files.writeString(coll, spec);
            Path junit = dir.resolve("junit.xml");
            int code = io.postfx.cli.Cli.main(new String[]{"run", coll.toString(), "--reporter-junit", junit.toString(), "--folder", "Users"});
            assertEquals(1, code, "the /users endpoint does not exist on the test server -> failing test");
            assertTrue(Files.readString(junit).contains("<testsuites"));
        }
    }

    @Test
    void runnerHonoursStopOnFailure() throws Exception {
        try (TestServer server = new TestServer(); ScriptExecutor scripts = new ScriptExecutor()) {
            Collection c = new Collection("x");
            for (int i = 0; i < 3; i++) {
                RequestItem r = new RequestItem("r" + i, "GET", server.url() + "/me");
                r.checks.add(new io.postfx.model.Check(CheckSource.STATUS, "", CheckOperator.EQUALS, "200"));
                c.items.add(r);
            }
            RunOptions o = new RunOptions();
            o.stopOnFailure = true;
            RunReport rep = new CollectionRunner(new RequestExecutor(new HttpEngine(), scripts)).run(c, new VariableContext(), new Settings(), o, null, null);
            assertEquals(1, rep.results.size());
            assertTrue(rep.stoppedOnFailure);
        }
    }

    @Test
    void postFxCollectionRoundTrip(@TempDir Path dir) throws Exception {
        Workspace ws = SampleWorkspace.create();
        Collection c = ws.collections.get(0);
        c.auth = new io.postfx.model.Auth(AuthType.OAUTH2);
        c.auth.oauth2.clientId = "app";
        c.auth.oauth2.accessToken = "secret-access-token";
        c.auth.oauth2.refreshToken = "secret-refresh-token";
        io.postfx.model.Environment env = new io.postfx.model.Environment("Dev");
        env.values.add(new io.postfx.model.KeyValue("host", "dev.example.com"));
        io.postfx.model.KeyValue pwd = new io.postfx.model.KeyValue("password", "p@ss");
        pwd.type = "secret";
        env.values.add(pwd);

        io.postfx.io.PostFxFormat.Options o = new io.postfx.io.PostFxFormat.Options();
        o.environments.add(env);
        o.removeSecrets = true;
        String text = io.postfx.io.PostFxFormat.exportText(c, o);
        JsonNode n = JsonUtil.MAPPER.readTree(text);
        assertEquals("collection", n.at("/postfx/format").asText());
        assertEquals(1, n.at("/postfx/version").asInt());
        assertFalse(text.contains("secret-access-token"), "tokens are removed");
        assertFalse(text.contains("secret-refresh-token"));
        assertFalse(text.contains("p@ss"), "secret values are removed");
        assertEquals("secret-access-token", c.auth.oauth2.accessToken, "the workspace collection is not changed");

        ImportResult r = Importer.importText(text, null);
        assertEquals("PostFX collection", r.format);
        Collection back = r.collections.get(0);
        assertEquals(JsonUtil.MAPPER.valueToTree(stripTokens(c)), JsonUtil.MAPPER.valueToTree(back), "everything else is kept");
        assertEquals(1, r.environments.size());
        assertEquals("dev.example.com", r.environments.get(0).values.get(0).value);
        assertEquals("", r.environments.get(0).values.get(1).value);

        // imported into the workspace it came from: the ids clash and are renewed, the content stays
        java.util.Set<String> used = new java.util.HashSet<>();
        io.postfx.io.PostFxFormat.collectIds(c, used);
        assertTrue(io.postfx.io.PostFxFormat.renewIdsIfUsed(r, used));
        java.util.Set<String> renewed = new java.util.HashSet<>();
        io.postfx.io.PostFxFormat.collectIds(back, renewed);
        assertTrue(renewed.stream().noneMatch(used::contains), "no id is shared any more");
        assertEquals(Items.flatten(c).size(), Items.flatten(back).size());
        // into another workspace: the ids are kept
        ImportResult fresh = Importer.importText(text, null);
        assertFalse(io.postfx.io.PostFxFormat.renewIdsIfUsed(fresh, java.util.Set.of()));
        assertEquals(c.id, fresh.collections.get(0).id);

        // tokens can be kept on request, and the legacy bare collection still imports
        o.removeTokens = false;
        assertTrue(io.postfx.io.PostFxFormat.exportText(c, o).contains("secret-access-token"));
        ImportResult bare = Importer.importText(JsonUtil.toPrettyJson(JsonUtil.MAPPER.valueToTree(c)), null);
        assertEquals("PostFX collection", bare.format);
        assertEquals(c.name, bare.collections.get(0).name);

        // the CLI converts to the PostFX format
        Path in = dir.resolve("demo.postman.json");
        Files.writeString(in, POSTMAN);
        Path out = dir.resolve("demo.postfx.json");
        assertEquals(0, io.postfx.cli.Cli.main(new String[]{"convert", in.toString(), "-o", out.toString(), "--to", "postfx"}));
        ImportResult converted = Importer.importFile(out);
        assertEquals("PostFX collection", converted.format);
        assertEquals("Demo", converted.collections.get(0).name);
    }

    private static Collection stripTokens(Collection c) {
        Collection copy = JsonUtil.copy(c);
        copy.auth.oauth2.clearToken();
        return copy;
    }
}
