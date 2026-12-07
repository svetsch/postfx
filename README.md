<img src="src/main/resources/io/postfx/ui/icons/postfx-128.png" alt="PostFX" width="96" align="right">

# PostFX

An API client and test runner built with **Java 21 + OpenJFX**, compatible with Postman collections and scripts.

![A request with its query parameters, its response and the checks that passed](docs/screenshots/request.png)

- **Requests**: all methods, query/path params, headers, raw / form / multipart / GraphQL / binary bodies, Basic / Bearer / API key / **OAuth 2.0** auth (all grant types, PKCE, automatic refresh) with inheritance from folders and collections, cookies, history, cURL paste.
- **Variables**: global, collection, environment, iteration data and local scopes (Postman precedence), dynamic variables (`{{$guid}}`, `{{$timestamp}}`…), resolved URL preview.
- **Scripts**: pre-request and test scripts in JavaScript (GraalJS, sandboxed) with the Postman `pm` API: `pm.test`, `pm.expect` (chai), `pm.response.to.have…`, `pm.environment/collectionVariables/globals/variables`, `pm.sendRequest`, `pm.execution.setNextRequest/skipRequest`, `CryptoJS`, lodash subset, `xml2Json`, JSON schema, legacy `tests[]` / `postman.*`.
- **No-code checks and extractors**: assert on status / time / headers / JSON paths / body, and extract response values into variables to chain requests (see [Extractors](#extractors)). Right-click a value in the response JSON tree to create them; test extractors on the last response without sending again.
- **Proxies**: several named HTTP proxy configurations (authentication, bypass list) switched from the toolbar, or the system proxy; `--proxy` on the command line.
- **Response preview**: images (PNG, JPEG, GIF, BMP, TIFF) and PDF documents (page navigation, zoom) are shown in the response, other formats open in the system viewer.
- **Runner (test chains)**: ordered selection, iterations, CSV/JSON data files, delay, stop on failure, `setNextRequest` loops; JUnit XML / JSON / text reports.
- **Import**: Postman collection v2.0/v2.1, environments and globals, OpenAPI 3.x and Swagger 2.0 (JSON/YAML, from a file or a URL), Insomnia v4, HAR, cURL. OpenAPI imports generate example bodies, status checks and JSON schema tests.
- **Code for HTTP clients**: cURL (bash / Windows), PowerShell, Wget, HTTPie, Python, JavaScript fetch, Java HttpClient and raw HTTP, with every variable replaced, also in test documents.
- **Response examples**: save a response as an example of its request (or write one); kept in Postman, OpenAPI (from the documented responses) and PostFX files, shown in test documents.
- **Variable auto-completion**: type `{{` (or Ctrl+Space) in any field to pick a variable, with its current value and scope.
- **PostFX collection files** (`*.postfx.json`): export and import a collection exactly as PostFX keeps it (checks, extractors, scripts, auth, docs), optionally with environments; tokens and secret values can be removed.
- **Export**: Postman v2.1 (checks are converted to script code and restored on re-import), **Java tests** (JUnit 5 + REST Assured, single class or complete Maven project) and **test documents** in **Word**, **Markdown** or **plain text** (test plan with expected results and response examples, or test report with actual results; choose the sections and test cases with a live preview).
- **Command line** for CI, **help** window with a full guide, snippet library, example collection, light and dark themes, About box with version and commit.

## Screenshots

| | |
|---|---|
| ![Checks without code and their results](docs/screenshots/checks.png) | ![The runner chains the requests of a collection](docs/screenshots/runner.png) |
| **No-code checks** on status, headers and JSON paths, next to scripted `pm.test`s | **Runner**: the whole collection as a test chain, with each request's details |
| ![Response examples of a request](docs/screenshots/examples.png) | ![Variable auto-completion](docs/screenshots/completion.png) |
| **Response examples**: "Save as example" keeps a response with its request | **Variable auto-completion** after `{{`, with each value and its scope |
| ![HTTP client code with the variables replaced](docs/screenshots/code.png) | ![Dark theme with the JSON response tree](docs/screenshots/dark.png) |
| **Code for HTTP clients** (here Python), every variable replaced | **Dark theme**; the response tree creates checks and extractors from a right-click |
| ![Test document export with a live preview](docs/screenshots/test-document.png) | ![A test document opened in Word](docs/screenshots/word.png) |
| **Test documents** in Word, Markdown or text: choose the sections and test cases | The **Word** document: summary linked to the test cases, response examples, checklists |

## Extractors

An extractor stores one value of a response in a variable, so the next requests can use it as `{{name}}`. Given this response:

```json
{
  "access_token": "eyJhbGciOiJIUzI1NiJ9.e30.sig",
  "user": { "id": 7, "roles": ["admin", "dev"] },
  "orders": [ { "id": 1001, "status": "paid" }, { "id": 1002, "status": "pending" } ]
}
```

| Variable | Source | Expression | Stored value |
|---|---|---|---|
| `token` | JSON path | `$.access_token` | `eyJhbGciOiJIUzI1NiJ9.e30.sig` |
| `userId` | JSON path | `user.id` | `7` |
| `lastOrder` | JSON path | `$.orders[-1].id` | `1002` |
| `orderIds` | JSON path | `$.orders[*].id` | `[1001,1002]` |
| `orderCount` | JSON path | `$.orders.length` | `2` |
| `orderUrl` | Header | `Location` | the header value |
| `status` | Body regex | `"status":\s*"(\w+)"` | `paid` (first match, group 1) |

In the workspace file and exported collections an extractor looks like this:

```json
{ "enabled": true, "variable": "token", "source": "JSON_PATH", "expression": "$.access_token", "scope": "ENVIRONMENT" }
```

The **Extract** tab shows, under each extractor, the value it would store from the last response of the request (from Send or the Runner), and updates it as you type. The guide (**F1 › Extractors**) has the complete reference.

## Build and run

Requirements: JDK 21 and Maven 3.9.

```bash
mvn package                 # build + tests -> target/postfx-<version>.jar and target/lib/
mvn exec:java               # start the desktop application from the sources
java -jar target/postfx-<version>.jar            # start the desktop application
java -jar target/postfx-<version>.jar --version  # version, git commit, build date
```

The workspace is stored in `~/.postfx/workspace.json`. Choose another data folder with `--data-dir <folder>`, the `POSTFX_HOME` environment variable or **Settings > Data folder**: several PostFX instances (on one computer or through a shared folder) can use the same folder, their changes are merged and picked up live.
On first start an example collection and the "Public demo APIs" environment are created: open **Welcome › Open the examples** or press **F1** for the guide.

## Native executable

```bash
mvn -Pnative package                         # target/native/PostFX/  (PostFX.exe + postfx-cli.exe, bundled runtime)
mvn -Pnative package -Djpackage.type=msi     # Windows installer (needs WiX Toolset 3 on the PATH)
mvn -Pnative package -Djpackage.type=deb     # Linux package (deb / rpm)
mvn -Pnative package -Djpackage.type=dmg     # macOS image (dmg / pkg)
```

The `native` profile uses `jpackage` and a jlink-trimmed Java runtime: the target machine needs no Java installation. The application and all its libraries are first merged into one jar, `target/postfx-<version>-all.jar` (maven-shade-plugin, service files of GraalJS merged), so the image's `app` folder holds a single `postfx.jar`. That jar also runs on its own with any Java 21: `java -jar target/postfx-<version>-all.jar`.
Two launchers are produced: `PostFX` (desktop application) and `postfx-cli` (console launcher for the command line).
Build on the operating system you are targeting.

## Command line

```bash
postfx-cli run collection.json -e dev.postman_environment.json --reporter-junit report.xml
postfx-cli run openapi.yaml --env-var baseUrl=http://localhost:8080 --bail
postfx-cli run collection.json -d data.csv -n 3 --folder "Smoke tests"
postfx-cli convert openapi.yaml -o api.postman_collection.json
postfx-cli convert api.postman_collection.json -o api.postfx.json --to postfx   # PostFX collection file
postfx-cli code collection.json --request "Get user" --client python -e dev.json   # code for an HTTP client
postfx-cli export-java collection.json -o ./api-tests --package com.acme.tests -e dev.postman_environment.json
postfx-cli export-doc collection.json -o test-plan.docx -e dev.postman_environment.json   # test document (.docx, .md or .txt)
postfx-cli run collection.json --reporter-doc test-report.docx                           # with actual results
postfx-cli --version
```

Use `java -jar target/postfx-<version>.jar <command>` when running from the jar. The exit code is `0` when every test passed.

## Version and commit

The About box (**Help › About PostFX**) and `--version` show the version, git commit (with an "uncommitted changes" marker), branch, commit date, build date and runtime versions.
The commit is recorded by `git-commit-id-maven-plugin` once the repository has at least one commit; before that it shows "unknown".

## Project layout

| Package | Content |
|---|---|
| `io.postfx.model` | Collections, folders, requests, environments, checks, extractors (JSON workspace model) |
| `io.postfx.engine` | Variables, HTTP engine, request preparation, checks, extractors, request executor, collection runner |
| `io.postfx.script` | GraalJS sandbox (`sandbox.js`) and the Java bridge behind the `pm` API |
| `io.postfx.io` | Importers (Postman, OpenAPI/Swagger, Insomnia, HAR, cURL), Postman and Java exporters, reports, data files |
| `io.postfx.cli` | Command line |
| `io.postfx.ui` | JavaFX user interface, help (`help.md`), styles |

## Tests

```bash
mvn test
mvn exec:java -Dexec.classpathScope=test -Dexec.mainClass=io.postfx.UiSmoke -Dexec.args=target/ui-smoke   # UI smoke run with screenshots
mvn exec:java -Dexec.classpathScope=test -Dexec.mainClass=io.postfx.Screenshots -Dexec.args=docs/screenshots   # the README screenshots
```

## Continuous integration and releases

`.github/workflows/build.yml` runs the tests and builds the Windows native image on every push to `main` (downloadable as a workflow artifact). Linux and macOS entries are present in the build matrix, commented out.
To publish a release, set the version in `pom.xml`, add a section to `CHANGELOG.md`, then push a matching tag:

```bash
git tag v0.10.0
git push origin v0.10.0
```

The workflow checks that the tag matches the pom version and creates the GitHub Release with the release notes from the changelog and the Windows native archive (`postfx-<version>-windows-x64.zip`).
