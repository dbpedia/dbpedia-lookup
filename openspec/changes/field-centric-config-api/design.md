# Design

## Context

See proposal.md (Why) for the problem. The current code that this design has to replace or keep:

- `Main` loads `LookupConfig` from `-c`, builds one `IndexWriter` with a `PerFieldAnalyzerWrapper` derived from the config's field types, and hands the same `LookupConfig` object to `LookupIndexer`/`LuceneIndexWriter` and to `LookupSearcher`. Both are put into the servlet context (`INDEXER`, `SEARCHER`).
- `LookupSearcherServlet.init()` loads the config a second time from the `configpath` init parameter. `QuerySettings` and the per-request field list (`createQueryMap`) come from this copy. `LookupSearcher.refresh()` calls `populateFieldsFromIndex()`, which writes fields found in the index into the other copy.
- `LookupIndexer.run(IndexConfig, values)` replaces `#VALUES#` with `VALUES ?<documentVariable> { ... }`, runs each `IndexField` query according to `indexMode`, and passes the `ResultSet` to `LuceneIndexWriter.indexResult`, which reads the bindings by the names `documentVariable` and `fieldName`.
- `LuceneIndexWriter` keeps an unbounded document cache between commits and loads existing documents from the last committed state (`DirectoryReader.open(directory)`, not an NRT reader). Loaded documents lose their field types, so typed fields (numeric, time, geo, stored_sorted) are rebuilt from stored values using the config's field types. `indexField` only adds values and skips values that are already present.
- Index requests are not serialized; nothing stops two runs from writing at once.

## Goals / Non-Goals

**Goals:**

- One in-memory source of truth for fields and settings, shared by search servlet, searcher and indexer, replaced atomically.
- Persistence of that configuration inside the index directory, without a second file that could get out of step.
- Index runs that replace document and field values, so the index reflects the data after a run.
- Keep the Lucene index format, the search response format and all per-request search parameters.

**Non-Goals:**

- Authentication for write endpoints. They stay unauthenticated, as today; documented as "must not be publicly reachable". A token can follow in its own change.
- Background or automatic reindexing after configuration changes (see specs: a change only changes the configuration).
- Multiple indexes or data sources per Lookup instance.
- Changing the scoring itself (query construction in `LookupSearcher.search` stays as it is, apart from where field definitions come from).

## Decisions

### 1. Immutable configuration snapshot behind an atomic reference

A new `LookupConfiguration` (fields + settings) is immutable after validation. A `ConfigurationStore` holds the current one in an `AtomicReference` and is put into the servlet context instead of the `configpath` init parameter. A search request reads the reference once and uses that snapshot for `QuerySettings` and the field list. An index operation reads it once at its start.

Alternatives: a read/write lock around a mutable config (blocks searches during writes, easy to get wrong), or reloading per request (that is today's problem). The snapshot makes the "never a mix" scenarios hold without locking searches.

### 2. Field model and validation

New classes `FieldDefinition` (`type`, `search`, `queries`; the name is its key, set from the map and not serialized), `FieldQuery` (`source`, `query`) and `SearchDefaults`. The configuration classes are immutable records; a `@JsonCreator` factory fills omitted values with their defaults, so nothing needs defensive copies. `LookupField` stays as the per-request working copy used by `LookupSearcher` (built from a `FieldDefinition` and then overridden by request parameters, as `createQueryMap` does today), so the scoring code is untouched.

Query validation uses Jena's `QueryFactory.create`. `#VALUES#` is a SPARQL comment, so the query parses with the placeholder in place. Checks: `isSelectType()`, not `isQueryResultStar()`, `getProjectVars().size() == 2`. The name of the first projected variable is stored with the parsed query and used to build the `VALUES` clause; the placeholder is replaced textually, as today.

Validation collects all errors of a request and returns them in one 400 body (`{"errors": [...], "warnings": [...]}`), each naming the field and, where relevant, the query position (`label[1]`).

### 3. ETag over a canonical form

The `ETag` is the hex SHA-256 of the configuration serialized as JSON with sorted keys and all defaults filled in (Jackson `ORDER_MAP_ENTRIES_BY_KEYS`, `SORT_PROPERTIES_ALPHABETICALLY`). Filling defaults first means an omitted value and an explicit default give the same `ETag`. Fields are sorted by name for the field-set `ETag`; query lists keep their order, because positions are part of the report.

### 4. Persistence in a configuration file

The configuration lives in `config.yml` in the data directory (`--data`, default `./data`), next to the index directory `index/`. The file is the source of truth: Lookup reads it at startup, and every change over the API is written back to it before the request returns. The file and the API are two equal ways to change the configuration; a hand edit takes effect at the next start.

When a configuration change arrives, `ConfigurationStore` (all writes `synchronized`) validates it, writes the new configuration to the file and only then swaps the in-memory snapshot. If writing fails, the request fails with 500 and the previous configuration stays active, so memory and file never disagree. The file is written to a temporary file in the same directory and moved over `config.yml` with `ATOMIC_MOVE`; where the target cannot be replaced (a single file bind-mounted into a container), it is overwritten in place with a warning. Index operations do not touch the file, so a change during a long run is durable immediately, and `clear` cannot lose the configuration.

Concurrent writers: requests in one process are serialized by the store. Lost updates between clients are prevented with an optional `If-Match` (412 on a stale `ETag`), checked inside the same lock as the change. Two processes on one data directory are prevented by Lucene's `write.lock` on `index/`.

Alternative considered first: the Lucene commit data. It keeps index and configuration in one commit, but the configuration cannot be read, versioned or edited without the API, a file given at startup only applied to an empty index (a surprising "stored configuration wins" rule), and a change during a run was only durable at the run's end. Rejected in favour of the file. Trade-off: comments in `config.yml` are lost when Lookup rewrites it.

### 5. One analyzer that follows the snapshot

The `IndexWriter` is created once, so its analyzer cannot be rebuilt. Instead of a `PerFieldAnalyzerWrapper` built at startup, Lookup uses a `DelegatingAnalyzerWrapper` whose `getWrappedAnalyzer(fieldName)` looks up the field's type in the current snapshot (`string` → `StringPhraseAnalyzer`, `ngram` → `NGramAnalyzer`, `uri` → `UriAnalyzer`, otherwise `StandardAnalyzer`). Analyzer instances are created once and reused. The `PER_FIELD_REUSE_STRATEGY` keeps token stream reuse correct per field.

Because an index operation pins its snapshot (decision 1) but the analyzer reads the current one, the analyzer takes its snapshot from a thread-local that the running operation sets, and falls back to the current snapshot otherwise.

### 6. Positional bindings

`indexResult` reads `ResultSet.getResultVars()` and takes position 0 as the document and position 1 as the value, instead of looking bindings up by `documentVariable` and `fieldName`. The field the values belong to is the `FieldDefinition` being run, and its type decides how values are stored (no more fallback chain between two configs).

### 7. Replace semantics: strip, then fill

Every run prepares its target documents before any query runs:

- **With `values`:** for each URI, load the document from the index (if any), remove the fields that this run will refill, and put it into the document cache. Without `fields` that is every field whose queries will run; with `fields` only the named ones. Fields that are skipped because a query lacks `#VALUES#` are not removed, so their values survive.
- **Without `values`, with `fields`:** iterate over all live documents, remove the named fields and write them back (`updateDocument`) before running the queries. The writer reads existing documents from the last commit, so this pass commits before the fill starts.
- **Rebuild, or no `values` and no `fields`:** `deleteAll()`, then run all queries unrestricted.

Then the queries run and add values as today. Before the final commit, documents that hold nothing but their id are deleted instead of written, so a resource that no query returns disappears. The restoring of typed fields when loading a document now uses the field definitions.

Alternative: delete the documents and rebuild them from scratch. Simpler, but loses fields whose queries cannot be restricted, and makes runs with `fields` impossible.

### 8. One index operation at a time

A single fair `ReentrantLock` around run, delete, clear and rebuild. Later requests wait. After each operation the writer commits, the searcher refreshes, and the lock is released, so the next search sees the result. A per-query failure is caught, recorded in the report, and the run continues with the next query.

Alternative: reject concurrent requests with 409. Waiting matches what clients do today (fire runs for several resources in a row) without making them retry.

### 9. HTTP surface

- `FieldsServlet` on `/api/config/fields/*` and `DataSourcesServlet` on `/api/config/dataSources/*` share one base, `NamedEntriesServlet`: `GET` on the collection returns the map, `GET`, `PUT` and `DELETE` on `/{name}`. `PUT` creates (201 with `Location`) or replaces (200); `If-None-Match: *` makes it create-only, `If-Match` replace-only. `POST` and writes on the collection are 405 with a hint. Every write touches exactly one entry, so validation errors always refer to one definition. `ConfigServlet` on `/api/config`: `GET` on the root returns the whole configuration (`dataSources`, `search`, `fields`) in the structure of `config.yml`; `PUT` on the root is 405; `GET` and `PUT` on `/search`. The paths mirror the file. Bodies are JSON only (415 otherwise) and parsed with duplicate-key detection; the file stays YAML. See section 15.
- `LookupIndexerServlet` keeps `/api/index/run`, `/delete`, `/clear` and gains `/rebuild`. Responses are the JSON run report. HTTP status: 200 for successful and partially failed runs (`"status": "success" | "partial"`), 400 for validation errors, 409 when no data source is set.
- CORS allows `GET,POST,PUT,DELETE,HEAD`.
- `/api/search/refresh` stays.

### 10. Startup and the old format

`Main` parses `-p`, `--data` (default `./data`), `--max-buffered-docs`, `--log-interval`, `--format-template` and the deprecated `-c`. Order at startup: read `config.yml` from the data directory; if there is none and `-c` is given, read that file and write it to `config.yml` (deprecation warning); if neither, start with no fields and default settings and write no file until the first change. Then open the index. A configuration file has the top-level keys `dataSources`, `search`, `fields`, in the same structure as the API. The key `dataSource` (one data source, as in an earlier development state of 1.2) is refused with a hint to `dataSources`; it was never released. If it has other keys (`lookupFields`, `indexPath`, ...), it is a 1.x config and is translated.

The 1.x translation maps `lookupFields` to fields without queries (copying every value, including weight 0 when omitted), the search values to the `search` block, and `indexPath`, `maxBufferedDocs`, `logInterval`, `formatTemplate` to the startup options; explicit CLI options win. `indexMode` names map as `INDEX_SPARQL_ENDPOINT` → `sparql`, `INDEX_ON_DISK` → `tdb`, `BUILD_AND_INDEX_ON_DISK` → `tdb_build`, `INDEX_IN_MEMORY` → `memory`; a 1.x search config has no data source, so the settings start without one.

The Dockerfile's default command becomes `java -jar /opt/app/lookup.jar --data /data`. An existing deployment that overrides the command with `-c /resources/config.yml` keeps working: the file is copied to `/data/config.yml` (re-copied on every fresh container if `/data` is not mounted), and its `indexPath` still places the index.

### 11. OpenAPI document: hand-written, checked by tests

The document is a hand-written `src/main/resources/openapi.yaml`, the single source. At startup Lookup loads it, sets `info.version` from the jar manifest, and serves it as YAML and, converted with Jackson, as JSON. A small `ApiServlet` serves it at `/api` only and picks the best match for `Accept` by q-value: HTML for `text/html`, YAML for `application/yaml` or `application/vnd.oai.openapi`, otherwise JSON; 406 if nothing fits; always `Vary: Accept`. Browsers put `text/html` first and get the page; `curl` and most HTTP libraries send `*/*` or nothing and get JSON. A filter on `/api/*` adds the `Link: </api>; rel="service-desc"` header (RFC 8631).

Alternative: separate URLs such as `/api/openapi.json` plus a JSON entry point at `/api`. Rejected: the OpenAPI document already lists every endpoint, so a second entry document would only duplicate it, and one URL per resource with content negotiation is the plainer HTTP design.

Alternative: generating the document from code annotations (swagger-core). Lookup uses plain servlets without JAX-RS, so annotations would describe little without rewriting the servlets, and generated descriptions tend to be thin, which is the opposite of what agents need. Rejected.

A hand-written document can drift from the code, so tests guard it:

- validate the document with an OpenAPI 3.1 parser;
- compare the routes and methods registered in `Main` with the document's paths and methods, both directions;
- validate every example against its schema;
- in the servlet tests, validate actual responses (status, body) against the documented schema for that operation and status, so an undocumented status or a changed body fails the build.

Per-field search parameters (`<field>Weight` etc.) cannot be expressed as OpenAPI parameters, because their names depend on the configured fields. They are explained in the search operation's description with a concrete example and a pointer to `listFields`, and the fixed parameters are documented as normal query parameters.

### 12. HTML page: bundled Swagger UI

For `text/html`, `/api` returns a small HTML page that loads Swagger UI and points it at `/api` with `Accept: application/json`. Swagger UI comes from the `org.webjars:swagger-ui` webjar (Apache 2.0) inside the fat jar; its assets are served from `/api/ui/*` by a resource servlet. The "Try it out" function sends requests to the same Lookup (relative `servers` URL).

Alternatives:

- Loading Swagger UI, Redoc or Scalar from a CDN: no dependency in the jar, but the page breaks without internet access and every visit calls a third party. Rejected.
- Redoc: nicer reading view, but no way to send requests from the page. Rejected for that reason.
- Rendering HTML ourselves from the document: full control, but a lot of work for what Swagger UI does already.

The webjar adds a few MB to the jar. The `/api/ui/*` assets are excluded from the route coverage test (they are not API operations), and the `Link` header filter skips them.

### 13. What is removed

The `configpath` init parameter and the second load in `LookupSearcherServlet`, `populateFieldsFromIndex()` and `createLookupField()`, the `config` multipart field, `IndexConfig`/`IndexField` as an API format, and the dead code in `LuceneIndexWriter` (commented constructors, `purge`). `LookupConfig` and `ConfigurationDocument` are removed: a small private mapping in `ConfigFile` reads the 1.x format, and `LookupConfiguration` is both the snapshot and the serialized form.

### 14. Implementation notes

Where the implementation refines or departs from the decisions above:

- **Classes.** `Main` only parses options; `LookupServer` builds the instance (index, store, servlets). `LuceneIndexWriter` is replaced by `LookupIndexer` (validation, runs), `DocumentSession` (strip, fill, flush), `DataSourceConnection` (the four modes) and `RunReport`. `LookupIndex` owns the writer, the searchers and the lock; `ConfigFile` reads and writes the configuration file.
- **Placeholder.** Queries are parsed with `#VALUES#` removed textually (decision 2 relied on it being a comment, which also holds). Values in a run must be absolute IRIs that can be written as `<...>`; others are a 400, so a value cannot inject SPARQL.
- **Defaults.** `type` defaults to `text`. The global search defaults changed to values that find documents on a fresh instance (see the settings spec); the 1.x translation keeps the 1.x values (0 for numbers, `XML`).
- **Reading the stored configuration** uses `IndexWriter.getLiveCommitData()` after opening the writer, instead of `SegmentInfos.readLatestCommit`.
- **Commit after failure.** Lucene's `IndexWriter` cannot drop uncommitted changes without closing (`rollback()` closes it), so an operation that fails still ends with a commit. A failing *query* is not an operation failure; it is reported and the run continues.
- **No intermediate commit.** The rewrite pass of a run without `values` (decision 7) writes the stripped documents and then reopens a near-real-time reader (`DirectoryReader.open(writer)`) instead of committing, so a run stays one commit and searches never see half of it.
- **Batches.** The document cache is written every 50,000 documents and the reader reopened; documents already stripped are not stripped again when reloaded, and documents left with only their id stay cached until the end.
- **What a run empties.** Fields without queries are emptied only when named in `fields`. In a run with `values` and without `fields`, a field is emptied only if all its queries contain `#VALUES#`; otherwise its skipped query would lose values.
- **409** is returned for every run and rebuild while no data source is set, also when no field has queries.
- **Request bodies** starting with `{` or `[` are read with the JSON parser; the YAML parser rejects valid JSON such as the escape `\/`. Other bodies are read as YAML.
- **Route coverage.** Servlet mappings are prefixes (`/api/index/*`), so each servlet declares the sub-paths it serves; the coverage test compares those endpoints, and probes every documented and undocumented method (undocumented methods must answer 405).
- **YAML in config files.** A `#` after a space starts a YAML comment, which cuts off an unquoted `#VALUES#`. Documentation and examples quote queries or use block scalars.

### 15. Named entries and several data sources

Fields and data sources are maps keyed by name, in `config.yml` and in the API. The name is the key and the path segment, never a body property, so it cannot disagree with the URL, and a rename is a delete plus a create. A list with `name` properties was the first version; maps make duplicate names impossible to write (the parser rejects a duplicate key) and make the paths mirror the file.

Several data sources: each query names its data source with `source`, because the indexing strategy belongs to the query, not the field: a field such as `label` can be filled from DBpedia with one query and from a local file with another, and values are merged per document URI. The search side stays one strategy per field. A query may leave out `source` while there is at most one data source, which keeps single-source files short and lets 1.x-shaped queries (plain strings) keep working.

References are checked on every change, in the store, against the resulting configuration: a field whose query names an unknown source, or has no source while several exist, is a 400 (the field is wrong); adding a second data source while sourceless queries exist, or deleting a source that is still named, is a 409 (the change conflicts with other definitions). An index run opens each needed source once, lazily, and closes all at the end; a source that cannot be opened fails only its own queries.

Write verbs: `PUT` creates or replaces, because the client chooses the name; `POST` on the collection is gone. `If-None-Match: *` gives create-only and `If-Match` replace-only, checked atomically with the change. Bodies are JSON only: accepting YAML on the API meant two syntaxes to document and test for no client that needed it; YAML remains for the hand-edited file.

Alternatives: one `dataSource` per field (rejected: the same field would need two definitions to combine sources); a source per field with all its queries (rejected: different sources usually need different queries anyway).

## Risks / Trade-offs

- [A hand edit of `config.yml` while Lookup runs is overwritten by the next API change] → The file header and the docs say to edit it only while Lookup is stopped.
- [Comments in `config.yml` are lost when Lookup rewrites it] → Documented; the examples keep their comments in the repository.
- [Refilling one field in all documents rewrites every document twice (strip, then fill)] → Acceptable for the expected index sizes; `rebuild` remains the faster path for whole-index changes and the docs say so.
- [Fields deleted from the configuration keep their stored values, which still appear in results until reindexed] → Intended by the specs; documented, and `rebuild` cleans up.
- [The document cache is unbounded during a run, as today; strip-then-fill with many `values` loads all of them first] → No worse than today for runs with `values`; runs without `values` go through the batched rewrite pass.
- [Dropping `populateFieldsFromIndex()` changes behaviour for anyone who started with `config-nofields.yml` and relied on fields appearing automatically] → Per the reading of today's code, those fields were not searchable anyway; the release notes call out the change and show how to define fields.
- [Unauthenticated write endpoints now also change search behaviour] → Same exposure class as the existing `/api/index/*`; documented, and a token is the obvious follow-up.

## Migration Plan

1. Release 1.2.0 (image `ghcr.io/dbpedia/lookup:1.2.0`, jar asset).
2. Existing deployments with `-c` keep starting; the search behaviour from the file is active, and the log warns about the old format. Indexing with the old `config` field stops working and returns 400.
3. To migrate: write the fields with their `queries` (each former indexer config query becomes an entry in the `queries` list of its field), then either write them into `config.yml` in the data directory, or add the data source with `PUT /api/config/dataSources/{name}` and the fields with `PUT /api/config/fields/{name}`; then `POST /api/index/rebuild`. The `-c` mount can be dropped once `config.yml` exists in a mounted data directory.
4. Rollback: run 1.1.0 again with its config file. The Lucene index format is unchanged; point 1.1.0 at `data/index` (its `indexPath`).

## Open Questions

- HTTP status for a partially failed run: 200 with `"status": "partial"` as decided above, or a 5xx so naive clients notice. Can be changed later without touching the specs.
