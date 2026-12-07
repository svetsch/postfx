# Getting started
PostFX is an API client and test runner compatible with Postman collections. Everything you edit is saved automatically in your workspace.

## Is my change saved?
- The bottom right corner of the window always shows the state of the workspace file: **✓ All changes saved** (green), **● Saving…** (amber, for about a second after a change) or **⚠ Not saved: click to retry** (red, e.g. the disk is full or the file is read-only). Its tooltip gives the time of the last save and the file; a click saves at once. The window title starts with ● while changes are waiting.
- Next to the **Save** button of a request: **✓ Saved** for a request of a collection, or **● Not saved in a collection** for a new request or one opened from the History: such a request only lives in its tab (also marked with ● in the tab) until you click **Save** (Ctrl+S) to put it in a collection.

## Data folder and several PostFX windows
Everything (collections, environments, globals, history and settings) is kept in `workspace.json` in the **data folder**, by default `.postfx` in your user folder. To choose another one, the first of these wins:
1. the `--data-dir <folder>` option when starting PostFX (e.g. in a shortcut): `postfx --data-dir D:\team\postfx`;
2. the `POSTFX_HOME` environment variable;
3. **Settings > Data folder > Change…** (used at the next start; **Copy my data** puts your current data there when the folder is empty; **Default** goes back to `.postfx`).

Several PostFX windows can use the same data folder, on one computer or on several through a shared network folder. Each one saves only what it changed: when another window saved in the meantime, both versions are merged, and every window picks up the others' changes within a few seconds (open tabs of a changed request, folder or environment are refreshed). Two windows can edit different requests, or different fields of the same request, without losing anything; when both changed the same value, the one saving last keeps its version and the status bar says so. The active environment and the open tabs stay per window.

## A first request in 30 seconds
1. Click **New request** (Ctrl+T), type a URL such as `https://postman-echo.com/get?hello=world` and press **Send** (Ctrl+Enter).
2. The response appears below: status, time, size, body (Pretty, Raw or Tree), headers and test results.
3. Click **Save** to store it in a collection.

## Explore the examples
The **PostFX Examples** collection (created at first start) is a guided tour. Select the **Public demo APIs** environment in the selector at the top right, then open the requests in order. Each request has a **Docs** tab explaining what it demonstrates:
- **1 - Basics**: query params, JSON and form bodies, headers, basic auth, path variables, dynamic variables.
- **2 - Checks & extractors**: a test chain built without code.
- **3 - Scripts**: Postman compatible pre-request and test scripts.
- **4 - Flow control**: loops with `pm.execution.setNextRequest()` in the runner.

Use **Help > Restore example collection** if you delete it.

## Screen layout
- **Left**: Collections, Environments and History.
- **Center**: one tab per open request, folder, environment or runner.
- **Top right**: active environment selector and quick look at its variables.
- **Bottom**: status bar (last result, workspace file and save state).

# Requests
## URL, method and params
The **Params** tab edits the query string of the URL: both stay in sync. Untick a param to keep it without sending it. Path variables written as `/users/:id` get their own table in the Params tab.

Under the URL bar PostFX shows the **resolved URL** (variables replaced). Hover the URL field to see the value of every variable used.

Tip: paste a **cURL command** directly into the URL field to import it.

## Headers
Headers support `{{variables}}`. PostFX adds `User-Agent`, `Accept`, `Content-Type` (for bodies) and auth headers when you did not set them.

## Body
- **raw**: JSON, text, XML, HTML or JavaScript. The language sets the default Content-Type. **Beautify** indents JSON and XML (XML attributes, comments and CDATA are kept as written; a message tells you when the body is not well-formed).
- **x-www-form-urlencoded**: key/value pairs, encoded for you.
- **form-data**: multipart; switch a row to **File** to upload a file.
- **GraphQL**: query + variables (sent as JSON).
- **binary**: the content of a file.

## Auth
Basic, Bearer token, API key (header or query), **OAuth 2.0** and **OpenID Connect** (see their pages). New requests use **Inherit auth from parent**: configure auth once on the collection or a folder (double-click it in the tree) and every request below inherits it.

## Bulk edit
Key/value tables have a **Bulk edit** toggle: one `key: value` per line, prefix a line with `//` to disable it.

## Response
The response pane shows the status, time and size, then the tabs **Body** (Pretty: indented JSON or XML; Raw: as received; Tree: JSON tree), **Headers**, **Test Results**, **Console** and **Request** (what was actually sent).

**Save as example** (above the response) keeps the response with the request: give it a name, it appears in the **Examples** tab.

After each send PostFX shows the **response body**. Choose another tab in **Settings › After sending, show**: Test results, Console, Headers, **Automatic** (jumps to the Console when a script fails and to Test Results when a test fails, otherwise the body) or **Keep the last selected tab**. The tab titles always show the test counts (for example "Test Results (3/4)" in red when one fails), so failures stay visible.

## Response examples
The **Examples** tab of a request keeps saved responses (Postman calls them examples): what the API answers, with a name, the status, the Content-Type and the body. They document the API and appear in the test documents (see **Test document**).
- **Save as example** above a response saves it (status, body and the headers that describe it: Content-Type, Location, `X-…`).
- In the **Runner**, right-click a request in the results > **Save response as example…** keeps the response it got in that run.
- In the collection tree, right-click a request > **Save last response as example…** keeps the last response it received in this session (from Send or a run).
- **+ Add example** writes one by hand; every field can be edited, **Beautify** indents a JSON or XML body, **Delete** removes the selected example.
- Postman collections keep their examples on import and export; OpenAPI imports create one example per documented response (from its example, or generated from its schema); PostFX files keep them.

## Code generation
**</> Code** (or right-click a request > **Code**) shows the code sending the request with an HTTP client: **cURL** (bash or Windows cmd), **PowerShell**, **Wget**, **HTTPie**, **Python** (requests), **JavaScript** (fetch), **Java** (HttpClient) or the **raw HTTP** message. Every variable is replaced by its value (choose the environment in **Values from**), path variables and the auth of the request (or the one inherited from its folder / collection) are applied, so the code can be pasted in a terminal as it is. Variables without a value are listed under the code. The chosen client is remembered. Other tabs: a Java (JUnit + REST Assured) test and the Postman JSON of the request.

Command line: `postfx-cli code collection.json --request "Get user" --client python -e dev.json`.

# OAuth 2.0
Select **OAuth 2.0** in the Auth tab of a collection, folder or request. Configuring it on the collection is recommended: every request inherits it and they share one token.

## Grant types
- **Client Credentials**: machine-to-machine. Needs the Access Token URL, Client ID and Client Secret.
- **Password Credentials**: adds Username and Password (legacy, avoid for new APIs).
- **Authorization Code**: interactive login in your browser. Needs the Auth URL, Access Token URL, Client ID, Client Secret and Callback URL.
- **Authorization Code (With PKCE)**: same with a code challenge (`S256` or `plain`), the recommended flow for public clients; the Client Secret is optional.
- **Implicit**: legacy browser flow returning the token directly.

Scope, Audience and State are optional. Every field accepts `{{variables}}`: keep secrets such as `{{clientSecret}}` in an environment.

## Getting a token
Click **Get New Access Token**. For Client Credentials and Password the token is requested immediately. For the browser flows, PostFX opens your browser on the Auth URL:
- with a Callback URL like `http://localhost:8765/callback` (register it at your provider), PostFX listens on that port and captures the redirect automatically;
- with any other Callback URL (for example `https://oauth.pstmn.io/v1/callback` already registered for Postman), copy the address shown by the browser after login and paste it into the dialog.

The **state** parameter is checked to protect against CSRF. **Cancel login** stops waiting for the browser.

## Using and renewing the token
The token is sent as `Authorization: Bearer <token>` (**Header Prefix** is configurable) or as a query parameter. You can also paste a token into the Access Token field.

With **Fetch / refresh the token automatically** enabled, before each request (single send, runner and command line):
1. an expired token is renewed with the refresh token when there is one;
2. otherwise Client Credentials and Password grants request a new token;
3. browser flows need **Get New Access Token** again (a message in the Console says so).

Token requests appear in the response Console. The token is saved with the workspace and exported to Postman.

## Client authentication
**Send as Basic Auth header** (default) sends `client_id:client_secret` as HTTP Basic; **Send client credentials in body** sends `client_id` and `client_secret` form fields instead. Public clients without a secret always send `client_id` in the body.

## Import and export
- Postman collections keep their OAuth 2.0 configuration both ways.
- OpenAPI / Swagger `oauth2` security schemes become OAuth 2.0 auth (client credentials, authorization code with PKCE, password or implicit, with the scopes of the flow).
- Java export: Client Credentials and Password grants fetch their token in the generated test (`oauthToken(...)`); for browser flows run the tests with `-Dvar.accessToken=<token>`.

# OpenID Connect
Choose **OpenID Connect** in the Auth tab to sign in with an identity provider such as Keycloak, Microsoft Entra ID, Auth0, Okta or Google. It works like OAuth 2.0 (same grant types, token renewal and options) with these additions.

## Discovery
Enter the **Discovery URL**: either the issuer (`https://login.example.com/realms/demo`) or the full `https://…/.well-known/openid-configuration` address, then click **Discover**. PostFX reads the provider's configuration and fills in:
- the Auth URL and Access Token URL;
- the issuer, the UserInfo endpoint and the key set address;
- the client authentication method the provider supports (Basic header or body);
- the PKCE method (`S256` when available) and a default scope (`openid profile email`).

The Discovery URL accepts `{{variables}}`, e.g. `{{issuer}}` with a different value per environment. When the endpoints are empty, discovery also runs automatically before a token request, in the app, the runner and the command line.

## Sign-in checks
- The `openid` scope is always requested.
- A random **nonce** is sent with browser sign-ins and must come back in the ID token (protection against replayed tokens).
- The ID token's **issuer** must match the discovered issuer and its **audience** must contain the Client ID.
- The ID token's signature is **not** verified: PostFX is a test tool, the API you call remains responsible for validating tokens.

## ID token and user info
After sign-in the decoded **ID token claims** are shown (sub, name, email, expiry…). **User info** calls the provider's UserInfo endpoint with the access token. **Token to send** chooses what is added to requests: the access token (usual) or the ID token (for APIs that expect it).

## Import and export
- OpenAPI `openIdConnect` security schemes become OpenID Connect auth with their discovery URL.
- Postman has no OpenID Connect type: collections are exported with OAuth 2.0 auth using the discovered endpoints.
- Java export: Client Credentials tokens are fetched in the test; when only the discovery URL is known the token endpoint is read from it at run time.

# Variables and environments
Write `{{name}}` anywhere: URL, params, headers, body, auth, checks, extractors.

## Auto-completion
Type `{{` in any field (URL, params, headers, body, auth, scripts…) or press **Ctrl+Space**: a list shows the variables in scope with their current value and where they come from (environment, collection, global, dynamic). Keep typing to filter (names starting with the text first, then names containing it), choose with **↑ / ↓** and press **Enter** or **Tab** (or click) to insert `name}}`; **Esc** closes the list. Secret-looking values (password, token, API key) are shown as ••••••.

## Scopes and precedence
From the highest to the lowest priority:
1. **Local** – set by scripts with `pm.variables.set()`; live for one request (or one runner run).
2. **Iteration data** – columns of the runner data file (CSV/JSON).
3. **Environment** – the active environment (top right selector).
4. **Collection** – collection variables (double-click a collection > Variables).
5. **Global** – Environments > Globals.

## Dynamic variables
Generated at each send: `{{$guid}}`, `{{$randomUUID}}`, `{{$timestamp}}`, `{{$isoTimestamp}}`, `{{$randomInt}}`, `{{$randomBoolean}}`, `{{$randomFirstName}}`, `{{$randomLastName}}`, `{{$randomFullName}}`, `{{$randomUserName}}`, `{{$randomEmail}}`, `{{$randomPassword}}`, `{{$randomWord}}`, `{{$randomCity}}`, `{{$randomCountry}}`, `{{$randomColor}}`, `{{$randomHexColor}}`, `{{$randomIP}}`, `{{$randomPhoneNumber}}`, `{{$randomPrice}}`, `{{$randomDatePast}}`, `{{$randomDateFuture}}`, `{{$randomUrl}}`, `{{$randomLoremSentence}}`.

## Environments
Create environments (Dev, Staging, Prod…) with the same variable names and switch between them with the selector. Double-click an environment in the list to make it active. Values changed by scripts and extractors are written back to the environment.

Importing an environment whose name already exists (ignoring case) **merges** it into that environment instead of creating a second one: new variables are added, existing ones take the imported value, and variables that are only in PostFX are kept. An empty imported value does not erase a value already set (exports often leave secrets empty). The import summary lists what was added and updated.

# Checks and extractors
Checks and extractors let you build tests and request chains **without writing code**.

## Checks
A check compares a part of the response with an expected value:
- **Source**: Status code, Response time, Header, JSON path, Body text, Body size.
- **Operator**: equals, not equals, contains, does not contain, >, >=, <, <=, exists, does not exist, matches regex, is empty, is not empty, type is.
- **Expected**: may contain `{{variables}}`, e.g. `{{userId}}`.

Each check appears in **Test Results** next to the `pm.test` results, and a ✔ / ✘ is shown next to the check itself.

## JSON paths
`$.data.items[0].id`, `data.items[0].id`, `$[0].name`, `items[-1]` (last), `items[*].id` (all ids, combine with contains), `items.length`, `$['key with spaces']`.

## Extractors
An extractor copies a value of the response into a variable after each response, e.g. `token` = JSON path `$.access_token`. The next requests use it as `{{token}}`. See **Extractors** for examples and how to test them on the last response.

## Without typing paths
Send the request, open **Body > Tree** in the response, right-click any value and choose **Add check** or **Extract into a variable**.

## Example chain
1. `POST /login` – extractor `token` = `$.token`
2. Collection auth = Bearer `{{token}}`
3. `GET /me` – check `JSON path id exists`
4. Run the collection in the **Runner**: login runs first and every following request is authenticated.

# Extractors
An extractor runs after the response (after the scripts and checks) and stores one value of it in a variable. This is how request chains are built without code: log in, extract the token, use `{{token}}` in the next requests.

Each extractor has:
- **Variable**: the name to store into, used later as `{{name}}`.
- **Source**: JSON path, Header, Body regex (group 1), Status code or Whole body.
- **Expression**: the path, header name or regex. It may contain `{{variables}}`, e.g. `$.orders[{{index}}].id`.
- **Scope**: environment (default), collection or global. With no active environment, an environment value only lives until the end of the send or Runner run: select an environment (or use the collection scope) to keep it.

Disabled extractors (unticked) are kept but not applied. When nothing matches, the variable is left unchanged and a warning appears in the **Console**.

## Example response
The examples below are evaluated on this response of `POST /orders`:
```
HTTP/1.1 201 Created
Location: /orders/1002
Content-Type: application/json

{
  "access_token": "eyJhbGciOiJIUzI1NiJ9.e30.sig",
  "expires_in": 3600,
  "user": { "id": 7, "name": "Ada Lovelace", "roles": ["admin", "dev"] },
  "orders": [
    { "id": 1001, "status": "paid" },
    { "id": 1002, "status": "pending" }
  ],
  "next page": null
}
```

## JSON path examples
- `$.access_token` → `eyJhbGciOiJIUzI1NiJ9.e30.sig`
- `user.id` → `7` (the leading `$.` is optional)
- `$.user.roles[0]` → `admin`
- `$.orders[-1].id` → `1002` (negative indexes count from the end)
- `$.orders[{{index}}].status` → `pending` when the variable `index` is `1`
- `$.orders.length` → `2`
- `$.orders[*].id` → `[1001,1002]` (arrays and objects are stored as JSON text)
- `$.user` → `{"id":7,"name":"Ada Lovelace","roles":["admin","dev"]}`
- `$['next page']` → `null` (quote keys with spaces or dots)
- `$.missing` → nothing: the variable is not changed

## Other sources
- **Header** `location` → `/orders/1002` (header names ignore case)
- **Body regex** `"status":\s*"(\w+)"` → `paid`: the first match in the body, group 1 (the whole match when the regex has no group)
- **Status code** → `201`
- **Whole body** → the full response text, e.g. to send it again in a later request

## Test on the last response
The **Extract** tab evaluates every extractor on the last response of the request (from **Send** or from a **Runner** run) and shows the value it would store under each line: ✔ `orderId = 1002`, or ✘ with the reason (not JSON, nothing at this path, no match, invalid regex…). The result follows what you type, so a path can be tuned without sending the request again. **▶ Test on last response** evaluates them again, e.g. after changing a variable used in an expression. The test stores nothing: variables are only set when the request is sent. Last responses are kept while PostFX is open.

Tip: send the request, open **Body > Tree**, right-click a value and choose **Extract into a variable**: the path is filled in for you.

## How extractors are saved
Extractors are part of the request in the workspace file and in exported collections (Postman exports also get equivalent test script code):
```
"extractors": [
  { "enabled": true, "variable": "token",   "source": "JSON_PATH", "expression": "$.access_token", "scope": "ENVIRONMENT" },
  { "enabled": true, "variable": "orderId", "source": "JSON_PATH", "expression": "$.orders[-1].id", "scope": "COLLECTION" },
  { "enabled": true, "variable": "orderUrl", "source": "HEADER",   "expression": "Location",       "scope": "ENVIRONMENT" },
  { "enabled": true, "variable": "status",  "source": "BODY_REGEX", "expression": "\"status\":\\s*\"(\\w+)\"", "scope": "ENVIRONMENT" }
]
```
Sources: `JSON_PATH`, `HEADER`, `BODY_REGEX`, `STATUS`, `BODY`. Scopes: `ENVIRONMENT`, `COLLECTION`, `GLOBAL`.

## The same in a script
An extractor is a shortcut for a test script line:
```
pm.environment.set("token", pm.response.json().access_token);
pm.collectionVariables.set("orderId", pm.response.json().orders.at(-1).id);
pm.environment.set("orderUrl", pm.response.headers.get("Location"));
```

# Scripts
Pre-request and test scripts are JavaScript (ES2022) with the Postman `pm` API, so most Postman scripts run unchanged. Scripts run in an isolated sandbox without file or Java access.

## Order of execution
For each request:
1. Collection pre-request → folder pre-request(s) → request pre-request
2. The request is sent
3. Collection tests → folder tests → request tests
4. Declarative checks, then extractors

## Pre-request script
```
// sign the request
const ts = Date.now().toString();
const sig = CryptoJS.HmacSHA256(ts + pm.request.body.raw, pm.environment.get("secret"))
                    .toString(CryptoJS.enc.Hex);
pm.request.headers.upsert({ key: "X-Signature", value: sig });
pm.variables.set("timestamp", ts);
```

## Test script
```
pm.test("Status code is 200", () => pm.response.to.have.status(200));

const json = pm.response.json();
pm.test("User is valid", () => {
    pm.expect(json).to.have.property("id");
    pm.expect(json.email).to.match(/@/);
    pm.expect(json.roles).to.include("admin");
});

pm.environment.set("userId", json.id);   // used by the next request
```

## Snippets
The list next to each script editor inserts common code at the cursor. Hover a snippet to preview it.

## Console
`console.log()`, `console.warn()` and `console.error()` output, script errors, extractor activity and the sent request appear in the **Console** tab of the response.

# pm API reference
## Variables
- `pm.variables.get/set/has/unset/toObject/replaceIn` – resolved value / local scope
- `pm.environment.*`, `pm.collectionVariables.*`, `pm.globals.*` – `get`, `set`, `unset`, `has`, `clear`, `toObject`
- `pm.environment.name`
- `pm.iterationData.get(name)` – runner data file

## Request (pre-request scripts can modify it)
- `pm.request.method`, `pm.request.url` (`toString()`, `query.add/remove/get`, `getHost()`, `getPath()`), `pm.request.url = "…"`
- `pm.request.headers.add/upsert/remove/get/has/toObject`
- `pm.request.body.raw`, `pm.request.body.update("…")`, `pm.request.body.mode`

## Response (test scripts)
- `pm.response.code`, `status`, `responseTime`, `responseSize`
- `pm.response.json()`, `pm.response.text()`
- `pm.response.headers.get(name)`, `pm.cookies.get(name)`

## Assertions
- `pm.test(name, fn)`, `pm.test.skip(name, fn)`
- `pm.response.to.have.status(200)` / `.header(name[, value])` / `.body(text)` / `.jsonBody(path[, value])` / `.jsonSchema(schema)`
- `pm.response.to.be.ok` / `.success` / `.json` / `.clientError` / `.serverError` / `.notFound` …
- `pm.expect(x)` (chai): `.to.equal / eql / deep.equal`, `.include / contain`, `.above / below / least / most / within`, `.a("string") / an("array")`, `.lengthOf(n)`, `.property(name[, value])`, `.nested.property("a.b")`, `.keys(...)`, `.members([...])`, `.match(/re/)`, `.oneOf([...])`, `.true / false / null / undefined / exist / empty / ok`, `.not`, `.satisfy(fn)`, `.closeTo(n, delta)`, `.throw()`
- Legacy: `tests["name"] = condition`, `responseBody`, `responseCode.code`, `postman.setEnvironmentVariable()`…

## Flow control (runner)
- `pm.execution.setNextRequest("name")` – jump to a request of the run
- `pm.execution.setNextRequest(null)` – end the current iteration
- `pm.execution.skipRequest()` – in a pre-request script: do not send this request
- `pm.info.requestName`, `pm.info.iteration`, `pm.info.iterationCount`, `pm.info.eventName`

## Calling other endpoints
```
pm.sendRequest({ url: "https://…/token", method: "POST",
                 header: { "Content-Type": "application/json" },
                 body: { mode: "raw", raw: JSON.stringify({ id: 1 }) } },
  (err, res) => pm.environment.set("token", res.json().token));
```

## Built-in libraries
`CryptoJS` (MD5, SHA1, SHA256, SHA512, HmacSHA1/256/512, enc.Hex/Base64/Utf8), `btoa` / `atob`, `require("uuid").v4()`, `require("lodash")` / `_` (common functions), `xml2Json(xml)`, `setTimeout`.

# Runner and test chains
The Runner executes a collection or folder as a **chain**: variables set by one request (extractors, `pm.environment.set`) are visible to the next ones.

## Starting a run
Right-click a collection or folder > **Run…**, or use the **▶ Run** button in the toolbar or in a folder tab.

## Options
- **Run order**: untick requests to skip them, use ↑ ↓ to reorder.
- **Environment**: environment used for this run.
- **Iterations**: repeat the whole chain.
- **Data file**: CSV (header row) or JSON array. One iteration per row; columns are variables (`{{column}}`, `pm.iterationData.get("column")`).
- **Delay**: pause between requests.
- **Stop on first failure**.
- **Keep variable values**: write the values set during the run back to the environment.

## Results
The result tree shows iterations, requests and every test. Select a request to see what was sent and received. **Export results** writes JUnit XML (for CI), JSON or a text summary.

## Loops and branches
```
// test script of "Poll status"
if (pm.response.json().state !== "DONE") {
    pm.execution.setNextRequest("Poll status");   // run it again
} else {
    pm.execution.setNextRequest("Download result");
}
```

# Import
**File > Import** (Ctrl+I) accepts files, **Import from text / link** accepts pasted content or a URL. The format is detected automatically:
- **PostFX** collection (`*.postfx.json`, with its environments if they were exported with it)
- **Postman** collection v2.0 / v2.1, environment, globals (an environment with an existing name is merged into it, see Environments)
- **OpenAPI 3.x** and **Swagger 2.0**, JSON or YAML
- **Insomnia** v4 export
- **HAR** (browser / proxy recording)
- **cURL** command (also by pasting it into the URL field)

## Importing a collection again
When an imported collection has the name of an existing one (ignoring case), PostFX asks what to do:
- **Merge** updates the existing collection, e.g. with a new version of a Postman collection or an OpenAPI document. Folders match by name; requests match by name, or by method and URL, in the same folder. A matched request takes the method, URL, body, auth, description and scripts of the import; its headers, path variables and parameters are merged by name; imported checks, extractors and response examples are added to yours (an example with the same name is replaced). What the import leaves empty (no body, inherited auth, no script, an empty variable value) keeps your value. New folders and requests are added, and the ones that are not in the import are kept. Collection variables are merged like environment variables.
- **Keep both** adds the import as a second collection.
- **Skip** does not import this collection.

The import summary says how many requests were added and updated. Open tabs of the merged collection are closed first.

## OpenAPI import
- One request per operation, grouped in folders by tag.
- `baseUrl` collection variable from `servers` (or `host` + `basePath`).
- Path parameters become path variables (`/pets/:petId`), required query parameters are enabled, optional ones are disabled.
- Example bodies are generated from schemas (or taken from `example`).
- Security schemes become collection / request auth with variables (`{{bearerToken}}`, `{{apiKey}}`…).
- Each operation gets a **status code check** for its documented success response and, for JSON responses, a **JSON schema test** generated from the response schema: import a spec and you immediately have a contract test suite.

# Export
## PostFX collection
Right-click a collection > **Export as PostFX collection…** (also **File › Export collection (PostFX)…**) writes a `*.postfx.json` file with the collection exactly as PostFX keeps it: folders, requests, checks, extractors, scripts, folder and collection auth, OAuth 2.0 / OpenID Connect settings and documentation. Nothing is converted, so this is the format to share a collection with other PostFX users or to keep it in Git.
- **Environments to include**: tick the environments to write in the same file (the active one is ticked); they are imported with the collection.
- **Remove OAuth 2.0 / OpenID Connect tokens** (on by default): access, refresh and ID tokens are personal and expire; the settings to get new ones are kept.
- **Remove the values of secret variables**: secret variables are kept with an empty value, to be filled in after the import.

**File › Import** reads the file back. When the collection is already in the workspace (same ids, e.g. imported twice), the copy gets new ids, so both can be kept side by side. On the command line: `postfx-cli convert collection.postman.json -o collection.postfx.json --to postfx [-e env.json]`.

## Postman
Right-click a collection > **Export as Postman collection**. Environments can be exported from their tab or the environments list. Checks and extractors are converted into equivalent test script code so the collection still works in Postman, and they are restored as checks when the file is imported back into PostFX.

## Java test cases
Right-click a collection or folder > **Export as Java tests**. PostFX generates a JUnit 5 + REST Assured test class (optionally a complete Maven project):
- one ordered `@Test` per request, sharing a `vars` map: chains keep working;
- variables initialised from globals, collection and the chosen environment; override with `mvn test -Dvar.baseUrl=…`;
- checks become `assertEquals` / `assertTrue` / `check(...)` assertions;
- extractors become `vars.put("token", text(json(response, "token")))`;
- common Postman script statements (`pm.response.to.have.status`, `pm.expect(...)`, `pm.environment.set`…) are translated; the rest is kept as `// TODO` comments.

The **</> Code** button of a request shows the Java code for a single request.

## Test document
Right-click a collection or folder > **Export test document** (also in the File menu). The document is a readable test plan, written as a **Word** document (`.docx`), **Markdown** (`.md`) or **plain text** (`.txt`); by default it contains:
- a summary table: test case ID, request, method, endpoint and expected result;
- the configuration: variables (secrets masked), authentication, scripts run for every request;
- one test case per request: description, method, URL (and the URL resolved with the chosen environment), path variables, query parameters, headers, body, setup script;
- **expected results**: every enabled check and the name of every `pm.test` of the test script, as a checklist;
- **response examples**: the examples saved with the request, otherwise the last response received (Send or Runner), with the status, the Content-Type and the body (indented; long bodies are shortened, images and PDF are not printed);
- the values passed to the next test cases (extractors), so the chain is documented;
- optionally a Pass / Fail line per test case for manual testing.

The export window chooses what goes into the document, with a **live preview** on the right:
- **Format**: **Word** (headings in the navigation pane, tables with a header row repeated on each page, shaded code, check boxes, links from the summary to each test case, numbered A4 pages), **Markdown** (for GitHub, GitLab, wikis) or **Plain text** (underlined headings, tables drawn with `+-|`, wrapped at 100 characters). The preview shows the Markdown the Word document is laid out from, or the text itself.
- **Variables from**: the environment used to resolve URLs and listed in the configuration.
- **Sections**: summary table, configuration, descriptions, request details (URL, authentication, query parameters, headers), request bodies, scripts, expected results, response examples, values passed to the next test cases, check boxes and result line. The choice is kept for the next export.
- **Test cases**: untick folders or requests to leave them out; test case IDs are numbered over the requests that remain, folders without any request are left out.

- **HTTP client code**: adds to each test case the code sending the request with the client of your choice (cURL, PowerShell, Python…), every variable replaced by its value.
- **Hide secret values** (on by default): secret variables, passwords, tokens and API key values in the code, and the values of response fields such as `access_token`, `refresh_token` or `password`, are shown as ••••••.

**All** / **None** tick or untick every test case. To document a single request, right-click it in the sidebar > **Test document for this request**: the same window opens with only this request ticked (tick more if needed).

**Copy** puts the preview on the clipboard, **Save…** writes the file in the chosen format and offers to **Open** it.

Literal passwords, tokens and secrets are never written; `{{variable}}` references are shown instead.

After a run, **Runner › Export results › Test report** writes the same document with the actual results: ✅ / ❌ per expected result with the failure message, status, response time, the response received in the run (when the request has no saved example) and a run summary.

Command line: `postfx-cli export-doc collection.json -o tests.docx -e env.json` (the extension of `-o` chooses Word, Markdown or text; `--format docx|md|txt` to choose otherwise; `export-md` is the same command), or `--reporter-doc report.docx` on `run`. `--sections summary,details,expected` keeps only the listed sections (`summary`, `configuration`, `descriptions`, `details`, `bodies`, `code`, `scripts`, `expected`, `examples`, `extracted`, `checklist`), `--request "Get user"` (repeatable) keeps only the named requests, `--client curl|curl-windows|powershell|wget|httpie|python|fetch|java|http` adds the client code (`--show-secrets` to show secret values).

# Command line
The same jar runs collections headless, e.g. in CI:
```
java -jar postfx.jar run collection.json -e dev.postman_environment.json --reporter-junit report.xml
java -jar postfx.jar run openapi.yaml --env-var baseUrl=http://localhost:8080
java -jar postfx.jar run collection.json -d data.csv --folder "Smoke tests" --bail
java -jar postfx.jar convert openapi.yaml -o api.postman_collection.json
java -jar postfx.jar convert api.postman_collection.json -o api.postfx.json --to postfx
java -jar postfx.jar export-java collection.json -o ./api-tests --package com.acme.tests
java -jar postfx.jar export-doc collection.json -o test-plan.docx -e dev.postman_environment.json
java -jar postfx.jar run collection.json --reporter-doc test-report.docx
```
The exit code is 0 when every test passed and 1 otherwise. Run `java -jar postfx.jar help` for all options.

# Proxies
Requests (and OAuth 2.0 / OpenID Connect token requests) can go through an HTTP proxy. The **⇄** button of the toolbar shows the proxy in use and switches between:
- **No proxy**: always connect directly.
- **System proxy** (default): the proxy configured in the operating system, or `-Dhttp.proxyHost` / `-Dhttps.proxyHost` when given to Java.
- one of your **saved proxies**, e.g. "Office" and "VPN", to switch between networks in one click.

## Managing proxies
**⇄ › Manage proxies…** (or **Settings › Proxies…**) lists the saved configurations: **+ Add**, **Duplicate**, **Remove**, and choose the **Active proxy** at the top. Each configuration has:
- **Name**, **Host** and **Port** of the proxy. It is an HTTP proxy, also used for `https://` URLs (CONNECT tunnel).
- **User name** and **Password** when the proxy asks for authentication (407), with Basic authentication (NTLM and Kerberos proxies are not supported). They are only sent to the proxy, never to the API.
- **No proxy for**: hosts reached directly, separated by commas: `localhost, 127.0.0.1, *.internal, .corp.example, <local>` (`*` is a wildcard, `*.internal` and `.corp.example` also match the domain itself, `<local>` matches names without a dot).

**Test** sends a GET request to the test URL through the selected configuration and shows the status or the error. Proxies are saved in the settings of the workspace file.

## Command line
```
postfx-cli run collection.json --proxy proxy.corp:3128
postfx-cli run collection.json --proxy http://user:password@proxy.corp:3128 --proxy-bypass "localhost, *.internal"
postfx-cli run collection.json --no-proxy
```
Without these options the command line uses the system proxy. Encode special characters of the password (`@` → `%40`).

# Keyboard shortcuts
- **Ctrl+Enter** – send the current request
- **Ctrl+S** – save (puts a new request in a collection; saves the workspace at once)
- **Ctrl+Space** – complete a `{{variable}}`
- **Ctrl+T** – new request
- **Ctrl+W** – close the current tab
- **Ctrl+I** – import
- **Ctrl+Shift+R** – open the runner for the current collection
- **Ctrl+L** – focus the URL field
- **F1** – help
- **F2 / Del** – rename / delete the selected item in the tree

# Troubleshooting
## Variables are not replaced
The resolved URL under the URL bar shows "(undefined variables)". Check that the right environment is selected (top right) and hover the URL field to see each variable. Remember that disabled variables are ignored.

## SSL errors
For self-signed certificates disable **Settings > Verify SSL certificates** (or use `-k` on the command line).

## Proxy errors
"Proxy authentication required (407)": check the user name and password of the proxy (**⇄ › Manage proxies…**). "Connection refused" or "timed out" for every request: the active proxy is not reachable from this network, switch to another one or to **No proxy**. A local server answers through the proxy by mistake: add its host to **No proxy for**.

## Script errors
Errors are listed in the response **Console** with the line number. Scripts are stopped after the script timeout (Settings).

## Where is my data?
Everything is stored in `~/.postfx/workspace.json` (a `.bak` copy of the previous version is kept next to it). Use the Postman export to share collections.
