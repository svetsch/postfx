# Changelog

## Unreleased
- **About box reworked**: the version reads as users expect, "0.10.0" for a release, "0.10.0 + 3 commits" for a build after that release, "0.11.0 (in development)" before the next one, with a **Release** / **Development build** / **Modified** badge and one sentence on how the build relates to the releases. Build, runtime and data folder details in sections, dates in local time, short commit (full one in the tooltip and in **Copy details**). Same wording in the window title and `postfx --version`
- Fix: **Open** after exporting a test document now opens it with its application for every format (a text document opened nothing on Windows); also received PDFs and images opened from the response viewer

## 0.10.0
- **Test documents in Word, Markdown or plain text**: the export window has a **Format** choice. Word documents have headings in the navigation pane, tables whose header row repeats on each page, shaded code blocks, check boxes, links from the summary to each test case and numbered A4 pages; plain text has underlined headings and tables drawn with `+-|`. **Open** after saving. Command line: `export-doc` (same as `export-md`) and `run --reporter-doc` (same as `--reporter-md`) choose the format by the file extension, or `--format docx|md|txt`
- **Response examples**: **Save as example** above a response keeps it with the request, as does **Save response as example…** on a result of the Runner and **Save last response as example…** on a request of the collection tree; the new **Examples** tab lists them (name, status, Content-Type and body, all editable, **+ Add example**, **Beautify**, **Delete**). Postman examples are imported and exported, OpenAPI imports create one example per documented response (from its example or schema), PostFX files keep them
- Test documents show the **response examples** of each test case, otherwise the last response received (or, in a test report, the response of the run): status, Content-Type and the indented body, shortened after 60 lines; binary bodies are not printed; `access_token`, `password` and similar fields are hidden unless **Hide secret values** is unticked. Section `examples` on the command line
- **Importing an environment merges it** into the environment with the same name (or id) instead of creating a copy: new variables are added, existing ones are updated, the others are kept; an empty imported value does not erase one already set. The import summary says what changed
- **Importing a collection that already exists** (same name) asks **Merge**, **Keep both** or **Skip**. Merge updates the matching requests (same folder and name, or same method and URL) with the imported method, URL, body, auth and scripts, merges headers and variables, adds the imported checks, extractors and examples, adds the new folders and requests and keeps everything else
- **Data folder** of your choice: `--data-dir <folder>` option, `POSTFX_HOME` environment variable or **Settings > Data folder** (with **Copy my data**). **Several PostFX instances can share it**, on one computer or through a shared folder: a save merges the changes another instance saved meanwhile (by collection, request, environment and field; the history of both is kept), and each instance picks up the others' changes within 2 seconds, refreshing the affected tabs
- Fix: in test documents, "Tested by / date" and "Notes" are on separate lines in Markdown as well

## 0.9.0
- Native image built from a single jar: the application and its libraries are merged into `postfx-<version>-all.jar` (also runnable with `java -jar`), and the image's `app` folder holds this one `postfx.jar` instead of 32 jars (51 MB instead of 76 MB). CI runs a JavaScript smoke test with the packaged command line launcher
- About box and `--version`: one consistent version. A release build shows its version (e.g. `0.8.1`) and "release 0.8.1 (tag v0.8.1)"; any other build shows `0.8.1-dev (commit)` and "development build, N commits after release 0.8.1", instead of a version and an unrelated tag side by side. The build fails when the commit is tagged with another version than pom.xml, or when pom.xml is older than the last release tag
- **Variable auto-completion**: typing `{{` (or Ctrl+Space) in any field, table cell, body or script lists the variables in scope with their current value and scope (environment, collection, global, dynamic); ↑ / ↓, Enter / Tab, Esc
- **Code for HTTP clients** (**</> Code** and request context menu): cURL (bash and Windows cmd), PowerShell, Wget, HTTPie, Python requests, JavaScript fetch, Java HttpClient and raw HTTP, with every variable replaced by its value (environment of your choice), path variables and inherited auth applied, and the variables without a value listed; the client is remembered. Command line: `postfx code <file> --request name --client python`
- **Test document**: optional HTTP client code for each test case (client of your choice, secret values hidden unless asked), **All / None** buttons for the test cases, **Test document for this request** in the request context menu; command line `export-md --request name --client curl --sections …,code`
- **Save state always visible**: "✓ All changes saved", "● Saving…" or "⚠ Not saved: click to retry" in the status bar (tooltip with the time and the file, click to save now), ● in the window title while changes wait, "✓ Saved" / "● Not saved in a collection" next to the Save button of a request, ● on the tab of a request that is not in a collection
- **PostFX collection files** (`*.postfx.json`): **Export as PostFX collection…** (collection context menu and File menu) writes the collection exactly as PostFX keeps it (checks, extractors, scripts, folder auth, OAuth 2.0 / OpenID Connect settings, docs), with the environments of your choice; OAuth tokens are removed by default, secret values on request. **Import** reads it back (also the bare collection JSON of older versions); a collection already in the workspace gets new ids instead of clashing. Command line: `convert … --to postfx`
- **Markdown test document** export: choose the sections (summary, configuration, descriptions, request details, bodies, scripts, expected results, extracted values, checklist) and the folders / requests to include, with a live preview, **Copy** to clipboard; the choices are kept for the next export. Command line: `export-md --sections …`

## 0.8.1
- Fix: the divider between the request and the response can be dragged again (it had become 0 px high in 0.7.0); split pane dividers have a wider grab area, a resize cursor and are highlighted on hover

## 0.8.0
- **Proxies**: several named proxy configurations (host, port, user name / password for Basic proxy authentication, "No proxy for" list with wildcards), switched from the new **⇄** toolbar button or **Settings › Proxies…**, with a **Test** button; "No proxy" and "System proxy" (default: the operating system proxy). Command line: `--proxy [user:password@]host:port`, `--proxy-bypass`, `--no-proxy`
- **Response preview** for images (PNG, JPEG, GIF, BMP, TIFF) and PDF documents (page navigation, zoom, fit, Ctrl + mouse wheel), detected from the Content-Type or the first bytes; **Open externally** opens any response in the system viewer; **Save…** suggests the right file extension
- **Test extractors on the last response**: the Extract tab shows the value each extractor would store from the last response of the request (Send or Runner), live while typing, or why nothing matches; nothing is stored
- New **Extractors** chapter in the guide and the README: example response, JSON path / header / regex examples with their results, the saved JSON form and the equivalent script
- Collection names are shown in bold in the sidebar
- Fixes for auth inherited from the folder or collection:
  - an empty `Authorization` (or API key) header, e.g. from an OpenAPI header parameter, no longer hides the inherited auth; OpenAPI `Authorization` header parameters are ignored as the specification requires; a request header with a value still wins, with a warning in the Console
  - pasting a cURL command into a request keeps its auth when the command has no credentials, and new requests from cURL inherit
  - requests reopened from the History keep the auth they inherited
  - Insomnia imports keep folder authentication
- Fix: changing the request timeout in the settings now also applies to the connection timeout without restarting

## 0.7.0
- Pretty layout for XML as well as JSON: XML responses are indented in the Pretty view (and in the runner and Markdown exports), **Beautify** formats XML request bodies; attribute order, namespaces, comments and CDATA are preserved, DTDs / external entities are refused
- **Markdown test document** export for a collection or folder: summary table, configuration, one test case per request with the request details and the expected results (checks and `pm.test` names) as a checklist, extracted values; secrets masked. After a run, a Markdown **test report** adds the actual results. Also on the command line (`export-md`, `run --reporter-md`)
- New look: design tokens for light and dark themes, flat buttons and inputs with accent focus rings, underline tabs inside editors and document tabs for open items, method and URL joined in one field with a coloured method, orange-tinted selection, roomier lists and trees, thin scroll bars, status pill, themed dialogs and menus, refined code colours
- **OpenID Connect** auth type: discovery from the issuer or `.well-known/openid-configuration` URL (endpoints, client authentication, PKCE, scopes), `openid` scope, nonce / issuer / audience checks on the ID token, decoded ID token claims, UserInfo call, option to send the ID token; automatic discovery before token requests (app, runner, CLI); OpenAPI `openIdConnect` schemes imported as OpenID Connect; Postman export as OAuth 2.0; Java export reads the token endpoint from the discovery document
- The response body is shown after every send (it used to switch to Test Results or Console on failures); new setting **After sending, show**: response body, test results, console, headers, automatic or keep the last tab
- Fix: the "</> Code" export dialog now uses its whole height for the code, also when it is resized

## 0.6.1
- Application icon: window title bars, welcome page, About box, and the Windows / macOS / Linux native launchers

## 0.6.0

### OAuth 2.0
- New **OAuth 2.0** auth type for requests, folders and collections
- Grant types: Authorization Code, Authorization Code with PKCE (S256 / plain), Implicit, Password Credentials, Client Credentials
- "Get New Access Token" opens the system browser; localhost callback URLs are captured automatically, other callback URLs (e.g. Postman's) by pasting the redirected address; state is verified
- Token sent as `Authorization` header (configurable prefix) or query parameter; client authentication as Basic header or in the body; scope, audience, state, refresh token URL
- Automatic renewal before requests (also in the runner and the command line): refresh token first, then a new token for client credentials / password grants
- Postman import/export of OAuth 2.0 settings, OpenAPI / Swagger `oauth2` security schemes, Java export fetches client credentials / password tokens, cURL export includes the token

### Fixes
- About box: the branch is no longer shown as a commit id for builds made from a tag

## 0.5.0

First public release of PostFX, a JavaFX API client and test runner compatible with Postman.

### Requests
- All HTTP methods, query and path variables (`/users/:id`), headers, bulk edit
- Bodies: raw (JSON, text, XML, HTML, JavaScript), x-www-form-urlencoded, multipart form-data with files, GraphQL, binary
- Auth: Basic, Bearer token, API key (header or query), inherited from folders and collections
- Cookies, history, resolved URL preview, paste a cURL command into the URL field, code generation (cURL, Java, Postman JSON)

### Variables
- Global, collection, environment, iteration data and local scopes with Postman precedence
- Dynamic variables (`{{$guid}}`, `{{$timestamp}}`, `{{$randomEmail}}`...)

### Scripts and tests
- Sandboxed JavaScript (GraalJS) pre-request and test scripts with the Postman `pm` API: `pm.test`, `pm.expect` (chai), `pm.response.to.have...`, variables, `pm.sendRequest`, `pm.execution.setNextRequest/skipRequest`, `CryptoJS`, lodash subset, `xml2Json`, JSON schema, legacy `tests[]` / `postman.*`
- No-code checks (status, time, headers, JSON path, body) and extractors to chain requests, created from the response JSON tree with a right-click
- Collection runner: run order, iterations, CSV/JSON data files, delay, stop on failure, `setNextRequest` loops, JUnit XML / JSON / text reports

### Import and export
- Import: Postman collection v2.0/v2.1, environments and globals, OpenAPI 3.x and Swagger 2.0 (JSON/YAML, file or URL), Insomnia v4, HAR, cURL
- OpenAPI import generates example bodies, status checks and JSON schema tests
- Export: Postman collection v2.1 (checks round-trip), Java tests (JUnit 5 + REST Assured, class or Maven project)

### Tooling
- Command line runner for CI (`run`, `convert`, `export-java`, `--version`)
- User guide, snippet library, example collection, light and dark themes, About box with version and git commit
- Native application images built with jpackage (bundled Java runtime)
