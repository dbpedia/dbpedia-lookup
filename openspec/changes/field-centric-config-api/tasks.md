# Tasks

All tests are JUnit 4 in `src/test/java` and run with `docker buildx build --target build --progress=plain .`. Write each test before the code it covers.

## 0. Preparation

- [x] 0.1 Merge `main` into `dev` (or fast-forward `dev`) and verify `git log main..dev` and `git log dev..main` show no missing release commits
- [x] 0.2 Write a test that starts a searcher on an index with fields that are not in the config (as with `examples/config-nofields.yml`) and searches one of them; record whether the field is found, to confirm or refute the `populateFieldsFromIndex()` finding in design.md (Context), and verify the test runs in the Docker build
  - Result (`LegacyIndexOnlyFieldTest`, against the 1.1.0 code): confirmed and worse. With a config without `lookupFields` every search fails with 500 (NullPointerException in `createQueryMap`). With a config that defines other fields, a field that exists only in the index is not searched. The test is removed with the old servlet in 2.1.

## 1. Configuration model

- [x] 1.1 Add `FieldDefinition` and `SearchDefaults` with the defaults from the field-configuration spec (tokenize `true`, weight `1`, other flags `false`) and verify a test that reads a field from YAML and from JSON gets the same object
- [x] 1.2 Add `Settings` with the blocks `dataSource` and `search`, data source (`sparql`, `tdb`, `tdb_build`, `memory`) and global search settings, defaults as in the settings-configuration spec, and verify tests for each mode's required values and for the defaults
- [x] 1.3 Add query validation with Jena `QueryFactory` (SELECT only, no `*`, exactly two projected variables, parse errors, missing `#VALUES#` as warning) that collects all errors with field name and query position, and verify one test per spec scenario under "Queries return key and value by position" and "Restricting queries to documents"
- [x] 1.4 Add validation of the field set (known types, unique names) and settings (format, boost formula, data source) returning `{"errors": [...], "warnings": [...]}`, and verify tests for unknown type, duplicate names, unknown format and invalid boost formula
- [x] 1.5 Add canonical JSON serialization and SHA-256 `ETag` for fields and settings, and verify tests that an omitted default and an explicit default give the same `ETag` and that the collection `ETag` does not depend on creation order
- [x] 1.6 Add `ConfigurationStore` holding an immutable `LookupConfiguration` in an `AtomicReference`, and verify a test that a snapshot taken before a replace stays unchanged after it

## 2. Search on the new model

- [x] 2.1 Change `LookupSearcherServlet` to take `QuerySettings` and the field list from one snapshot per request (no `configpath`, no second load) and build per-request `LookupField` copies from `FieldDefinition`, and verify tests that per-request overrides (`labelWeight`, `labelExact`, aliases, `maxResults` with `maxResultsCap`) behave as before
- [x] 2.2 Remove `populateFieldsFromIndex()` and `createLookupField()` from `LookupSearcher`, and verify a test that a field present in the index but not defined is not searched
- [x] 2.3 Verify with a concurrency test that searches running while a field is updated all succeed and each uses either the old or the new definitions
- [x] 2.4 Move `formatTemplate` to the startup option `--format-template` and verify a test that an XML search result is transformed with the given template

- [x] 2.5 Add `src/main/resources/openapi.yaml` (OpenAPI 3.1) with shared schemas (field, search defaults, settings blocks, run report, error body), serve it at `GET /api` with `info.version` from the manifest and content negotiation (JSON default, YAML on request, 406, `Vary: Accept`), add the `Link: </api>; rel="service-desc"` filter on `/api/*`; verify tests for "Version matches", "Valid document", "Default is JSON", "YAML on request", "Unsupported format" and "Link header"
- [x] 2.6 Serve an HTML page for `Accept: text/html` at `/api` with Swagger UI from the `org.webjars:swagger-ui` webjar (assets under `/api/ui/*`, pointed at `/api` as JSON), and verify tests "Browser opens the API root" (status, content type, page references only local assets) plus a manual check that the page renders with networking disabled and "Try it out" runs a search
  - Result: headless Chrome with all host names except localhost unresolvable renders the page with all 18 operations; assets come only from `/api/ui/`. Requests from the page were not clicked through; the same requests are covered by `ContractTest`.
- [x] 2.7 Add the test harness that keeps the document honest: route coverage in both directions, every example valid against its schema, unique verb-first `operationId`s, and a helper that validates servlet responses against the documented schema; verify the tests fail when a route or example is removed from the document
- [x] 2.8 Document `search` and `refresh` in `openapi.yaml` (fixed parameters, per-field parameters explained with the example from the api-description spec, examples for each format and for 400), validate search responses in the servlet tests with the helper from 2.7, and verify the coverage and example tests pass

## 3. Field and settings API

- [x] 3.1 Add `FieldsServlet` on `/api/config/fields/*` with `POST` on the collection (201 with `Location`, 409 if it exists, 400 without name), `GET` (all, one, 404), `PUT /{name}` (200, 404, 400 on rename or invalid), `DELETE /{name}` (204, 404), YAML or JSON bodies, `ETag` on reads, and verify one servlet test per scenario in the field-configuration spec's reading, creating, updating and deleting requirements
- [x] 3.2 Add `ConfigServlet` with `GET /api/config` (whole configuration) and `GET`/`PUT` on `/api/config/dataSource` and `/api/config/search`, ignoring `indexPath` with a warning, and verify servlet tests for each scenario in the settings-configuration spec's reading and updating requirements
- [x] 3.3 Verify with a test that a weight change via `PUT /api/config/fields/label` applies to the next search, and that changing `queries` leaves the indexed values unchanged
- [x] 3.4 Allow `PUT` and `DELETE` in the CORS filter and verify a preflight request for `PUT /api/config/fields/label` is answered with those methods
- [x] 3.5 Document the field and settings operations in `openapi.yaml` (`listFields`, `getField`, `createField`, `updateField`, `deleteField`, `getSettings`, `getDataSource`, `updateDataSource`, `getSearchSettings`, `updateSearchSettings`) with side effects stated and examples for every status, validate the servlet responses with the helper, and verify the coverage and example tests pass
- [x] 3.6 Document the field model and the `/api/config/fields` and `/api/config` endpoints in `doc/server.md`, with the note that write endpoints are unauthenticated and must not be publicly reachable, and verify the documented examples run against a local container

## 4. Indexing on the field definitions

- [x] 4.1 Change `LuceneIndexWriter.indexResult` to read bindings by position (`getResultVars()`) and store values by the running field's type, and verify a test with free variable names indexes document and value correctly
- [x] 4.2 Replace the startup `PerFieldAnalyzerWrapper` with a `DelegatingAnalyzerWrapper` that resolves the field type from the operation's snapshot, and verify a test that a field changed from `text` to `string` is analyzed as one term in the next run
- [x] 4.3 Rewrite `LookupIndexer.run` to take the snapshot, `values` and `fields` instead of an `IndexConfig`, build the `VALUES` clause from the first projected variable, reject unknown fields and named fields without `#VALUES#` with 400, skip unnamed ones with a warning, and fail with 409 without a data source; verify one test per scenario in the indexing spec's run, unknown-field and cannot-be-restricted requirements
- [x] 4.4 Implement strip-then-fill for runs with `values` (remove refilled fields, keep skipped ones, delete documents left with only their id) and verify tests "Removed value disappears", "Document without results disappears", "Only named fields are replaced" and "Unnamed field without placeholder"
- [x] 4.5 Implement runs without `values`: with `fields` a rewrite pass over all documents followed by the fill, without `fields` a rebuild; add `POST /api/index/rebuild`; verify tests "Refill one field everywhere" and "Rebuild after a type change"
- [x] 4.6 Use the field definitions when restoring typed fields of loaded documents, and verify a test that a numeric field keeps range search working after its document is partially reindexed
- [x] 4.7 Add the run report (per field and query: bindings, duration, error; status `success` or `partial`), continue after a failing query, log it, and return it as the JSON response; verify tests for a successful run and for one failing query against a stub endpoint
- [x] 4.8 Serialize run, delete, clear and rebuild with one fair lock, refresh the searcher before releasing it, and verify tests "Two runs at once", "Field change during a run" and "Search after reindex"
- [x] 4.9 Reject the old multipart field `config` with 400 pointing to `/api/config/fields`, and verify a servlet test
- [x] 4.10 Document `runIndex`, `deleteDocuments`, `clearIndex` and `rebuildIndex` in `openapi.yaml` (multipart `values` and `fields`, run report examples for success and partial failure, 400 and 409 examples), validate the servlet responses with the helper, and verify the coverage and example tests pass
- [x] 4.11 Rewrite `doc/indexing.md` for field queries, positional bindings, `values`, `fields`, rebuild and the run report, update `examples/` to the new format, and verify an example field set indexes the example data in `examples/` with a local container

## 5. Startup and persistence

- [x] 5.1 Store the configuration in `config.yml` in the data directory: read it at startup, write every change atomically before the request returns (500 and no change if writing fails), serialize writes and support optional `If-Match` (412); verify tests "Restart keeps the configuration", "Changes are written to the file", "File edited while stopped", "Write fails", "Clear keeps the configuration across restarts", "Lost update prevented" and "Current ETag"
  - Result: first implemented with the Lucene commit data, then moved to `config.yml` (design section 4).
- [x] 5.2 Rework `Main` options: `-p`, `--data` (default `./data`), `--max-buffered-docs`, `--log-interval`, `--format-template`, deprecated `-c` (copied to `config.yml` if there is none); verify tests "Plain start", "File in the data directory", "Copied to the data directory", "Configuration file wins" and "Invalid file"
- [x] 5.3 Detect a 1.x config in `-c` by `lookupFields` and translate it (fields without queries, weight 0 when omitted, settings, startup options, deprecation warning), and verify tests "Existing installation starts" and "Old config keeps its search behaviour" with `examples/config.yml`
- [x] 5.4 Change the Dockerfile default command to `java -jar /opt/app/lookup.jar --data /data` and verify the image starts without a mount, writes `config.yml` to a mounted `/data`, and still starts with `-c /resources/config.yml` and a mounted 1.x file
- [x] 5.5 Remove dead code (`configpath` init parameter, `IndexConfig`/`IndexField` as API format, commented constructors and `purge` in `LuceneIndexWriter`) and verify the build and all tests pass
- [x] 5.6 Update `README.md` for starting without a config, the new options and the endpoints (pointing to `GET /api` as the reference), and verify the quick-start commands run as written

## 6. Integration and release

- [x] 6.1 End to end against a local container and a SPARQL endpoint: start once with a new-format `-c` file and once without arguments using `PUT /api/config/dataSource` and `POST /api/config/fields`, update and delete a field, rebuild, search, reindex and delete single documents by `values`, send invalid fields (400, previous state kept), restart and compare `ETag`s; record the commands and results in the PR description
  - Result: `lookup:e2e` image against https://dbpedia.org/sparql — start with `-c /resources/dbpedia.yml` (4 fields, run for Berlin and Leipzig, search and type filter); start without arguments (empty fields, `{"docs":[]}`, 409 without data source, field create/409/400/update/delete over HTTP, YAML body, unknown field 400, run, rebuild removes Berlin, delete Leipzig); restart with identical fields and settings `ETag`s; 1.x command `-c /resources/config.yml` starts with deprecation warning and translated fields. Found and fixed: 409 was skipped when no field had queries.
- [x] 6.2 Give an AI agent only the base URL of a running Lookup and ask it to create a field, index one document and search for it; verify it succeeds using the OpenAPI document from `GET /api` alone, and fix any description it misreads
  - Result: an agent given only the base URL found `/api` by guessing, read the YAML description, set the data source, created a `label` field, indexed only `http://dbpedia.org/resource/Leipzig` and found it with `query=Leipz`, with no failed request. Fixed from its feedback: `/` and `/api/` redirect to `/api` and every other path answers 404 with a pointer and the `service-desc` link; the first-use steps index with `values` and warn that a rebuild on a large endpoint is unbounded; index requests are documented as blocking; the `queryByDefault` default is called out in `createField`; `text` is described as matching prefixes; the `#VALUES#` expansion and FILTER placement are shown; examples use a language filter and are consistent.
- [x] 6.3 Set the pom version to `1.2.0` and verify the built jar logs `DBpedia Lookup 1.2.0`
- [x] 6.4 Write the 1.2.0 release notes following `docs/release-notes-style-guide.md` in the Databus repo, with an upgrade note and the migration steps from design.md, and verify they cover every **BREAKING** item in proposal.md

## 7. Named entries and several data sources

- [x] 7.1 Change `fields` and `dataSources` to maps keyed by name in the model, `config.yml` and `GET /api/config`, with the name taken from the key and never serialized, duplicate keys rejected, and the old `dataSource` key refused with a hint; verify `ConfigurationModelTest`, `ValidationTest` and `StartupTest`
- [x] 7.2 Add `FieldQuery` (`source`, `query`; a plain string is a query without source), reference validation (unknown source 400 on field writes; ambiguous or used sources 409 on data source writes and deletes), and verify `ConfigurationStoreTest` "queriesMustFindTheirDataSource" and the `ConfigApiTest` cases
- [x] 7.3 Add `NamedEntriesServlet` with `PUT` create-or-replace (201/200), `If-None-Match: *` (412), name in the body (400), JSON-only bodies (415), `POST` 405, and `DataSourcesServlet`; verify `FieldsApiTest` and `ConfigApiTest`
- [x] 7.4 Run each query against its own data source, open sources lazily once per run, record `source` in the run report, and verify `IndexingTest` "twoDataSourcesFillTheSameDocuments"
- [x] 7.5 Update `openapi.yaml` (`listDataSources`, `getDataSource`, `createOrReplaceDataSource`, `deleteDataSource`, `createOrReplaceField`, `FieldQuery`, maps in `Configuration`, 415), the examples in `examples/`, `README.md`, `doc/server.md`, `doc/indexing.md` and the release notes, and verify `ContractTest`, `ApiDescriptionTest` and all tests pass
- [x] 7.6 Make the configuration classes immutable records, merge `ConfigurationDocument` into `LookupConfiguration`, and replace `LookupConfig` with a small 1.x mapping in `ConfigFile`; verify all tests pass unchanged in behaviour

## Workflow follow-up

- Commit and push to `dev` (builds `ghcr.io/dbpedia/lookup:dev`); Jan opens the PR `dev` → `main` and publishes release `1.2.0`.
- After the release, verify the `lookup.jar` and `lookup.jar.sha256` assets and the `:1.2.0` and `:latest` images exist.
- Archive the change after review.
