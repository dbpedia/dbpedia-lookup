# Proposal

## Why

Lookup is configured through two documents that only meet through field names. The search config (`LookupConfig`, read once at startup via `-c`) holds weights, search flags and boosts, but also each field's `type` and indexer settings. The indexer config (`IndexConfig`, sent with every `POST /api/index/run`) holds the field names, their SPARQL queries, the data source and optionally a `type` again. Nothing checks that the two agree. A misspelled field name leaves a field in the index that is never searched. A `type` that differs between the two makes the indexer store values one way while the searcher queries them another way, and search quietly returns wrong results. On top of that the search servlet loads its own second copy of the config, and `populateFieldsFromIndex()` mutates the copy shared by indexer and searcher on every refresh.

Name, type, search behaviour and the queries that fill a field belong together. Ad-hoc indexer configs per run are not a use case; the goal is a consistent index. And Lookup should be configurable at runtime over HTTP, so it can run from the image alone, without a mounted config file.

## What Changes

- **Field-centric model.** A field is one definition, named by its key, with `type`, `search` (the default search behaviour, still overridable per request) and `queries` (a list of SPARQL `SELECT` queries that fill the field, each naming the data source it runs against with `source`). Each query returns key and value by position: the first projected variable is the document URI, the second the value. Variable names are free; `documentVariable` is gone.
- **Named entries, paths that mirror the file.** Fields and data sources are maps keyed by name, in the API and in `config.yml`; `/api/config/fields/label` is `fields.label`. `PUT /api/config/fields/{name}` creates or replaces one field, `GET` reads one or all, `DELETE` removes one; the same for `/api/config/dataSources/{name}`. `If-None-Match: *` creates only. There is no `POST` and no bulk replace. Bodies are JSON; the file is YAML. Invalid definitions are rejected with 400 and the previous state stays active. Reads return an `ETag`.
- **Data sources and search settings.** Any number of named data sources (SPARQL endpoint, TDB2, files or collection), so one index can combine, for example, labels from DBpedia with codes from a local file; and one `search` block (boosts, fuzzy parameters, `maxResults`, `maxResultsCap`, `minScore`, `format`, `boostFormula`) at `/api/config/search`. `GET /api/config` reads the whole configuration. Data sources are configuration, not part of an index request; a query without `source` runs against the only data source.
- **A configuration change only changes the configuration.** Lookup does not index, mark or report anything when fields or settings change. Search settings apply from the next search request; `type` and `queries` apply to every index run after the change.
- **BREAKING: Index runs use the field definitions.** `POST /api/index/run` takes `values` (document URIs) and optionally `fields` (field names). It runs the queries of the named fields, or of all fields, restricted to `values` through `#VALUES#`. A field name that does not exist is a 400 and nothing is indexed. Reindexing replaces: without `fields` each document in `values` is removed and rebuilt; with `fields` only those fields are replaced in those documents. The multipart field `config` is removed.
- `POST /api/index/delete` (remove documents by `values`) and `POST /api/index/clear` stay. New: `POST /api/index/rebuild` rebuilds the whole index from the field definitions.
- **Run report.** Index runs log and return, per field and query, the number of bindings, the duration and any error. A failing query does not stop the others; the run reports a partial failure.
- **Persistence.** The configuration lives in `config.yml` in the data directory, next to the index. Lookup reads it at startup and writes every change over the API back to it, so it can be changed over HTTP or by editing the file while Lookup is stopped. Optional `If-Match` prevents lost updates.
- **BREAKING: Startup.** `-c` is deprecated. Without arguments Lookup starts on port 8082 with the data directory `./data` (`config.yml` and `index/`), or an empty configuration. `-c <file>` is still accepted: if there is no `config.yml` yet, the file is copied there (a 1.x config is translated), with a deprecation warning. The Docker default command becomes `--data /data` and drops `-c /resources/config.yml`.
- **OpenAPI description.** `GET /api` returns an OpenAPI 3.1 document of the whole HTTP API, JSON by default, YAML or an interactive HTML documentation page (bundled Swagger UI, no CDN) through content negotiation, and every API response carries `Link: </api>; rel="service-desc"`. It is written for AI agents as much as for people: verb-first `operationId`s, descriptions that state side effects, and a validated example for every request and response.
- **Removed:** the second config load in `LookupSearcherServlet`, `populateFieldsFromIndex()`, and the field `type` in index runs. Only defined fields are searchable.
- Release as **1.2.0** after merging `dev` into `main`.

## Capabilities

### New Capabilities

- `field-configuration`: field definitions (name, type, search defaults, queries), their validation, the `/api/config/fields` endpoints, and how they drive search.
- `settings-configuration`: the named data sources and the global search settings, the endpoints `/api/config/dataSources/{name}` and `/api/config/search`, JSON bodies, and `GET /api/config` for the whole configuration.
- `indexing`: index runs over the field definitions: reindexing and removing single documents by `values`, restricting runs to fields, full rebuild, clear, and the run report.
- `api-description`: the OpenAPI document at `/api` with content negotiation, and the rules that keep the document complete and usable for agents.
- `server-startup`: starting without a config, persistence of fields and settings with the index, the initial config file, and reading the old config format.

### Modified Capabilities

None. The project has no specs yet.

## Impact

- **Code:** `Main`, `LookupSearcherServlet`, `LookupIndexerServlet`, `LookupSearcher`, `LookupIndexer`, `LuceneIndexWriter`, `QuerySettings`; `LookupConfig`, `LookupField`, `IndexConfig`, `IndexField` are replaced by the new model or kept only to read the old format. New servlets for `/api/config/fields`, `/api/config` and `/api` (the OpenAPI document); a hand-written `src/main/resources/openapi.yaml`.
- **HTTP API:** new endpoints; `POST /api/index/run` changes its parameters (breaking). `/api/search` keeps its parameters and per-request overrides.
- **Operations:** the config mount is no longer needed; the index volume now also holds the configuration. All write endpoints remain unauthenticated and must not be publicly reachable.
- **Docs:** `README.md`, `doc/server.md`, `doc/indexing.md`, `examples/`, release notes with a migration guide.
- **Dependencies:** Jena's `QueryFactory` (already a dependency) parses and validates queries. At runtime, the Swagger UI webjar (Apache 2.0) for the HTML page, served from the jar. Test scope only: an OpenAPI parser and a JSON Schema validator to check the document, its examples and actual responses.
