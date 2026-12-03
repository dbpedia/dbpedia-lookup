# Release Notes

The notes of each GitHub release, newest first.

## 1.2.0

```markdown
# Lookup 1.2.0

## Features

- **Configure Lookup over HTTP**: Fields (type, search defaults and the SPARQL queries that fill them) are created, changed and removed with `/api/config/fields`; the data source and the search settings with `/api/config/dataSource` and `/api/config/search`. `GET /api/config` returns the whole configuration in the structure of a config file. A change only changes the configuration. Optional `If-Match` with the `ETag` prevents lost updates between clients.
- **One configuration file**: `config.yml` in the data directory (`--data`, default `./data`, next to `index/`) is the configuration. Lookup reads it at startup and writes every change made over the API back to it, so you can configure Lookup over HTTP or by editing the file while it is stopped. Without the file Lookup starts empty.
- **Index runs from the field definitions**: `POST /api/index/run` takes only `values` (document URIs) and `fields`. Reindexing replaces values, so values that are gone from the data disappear from the index. New: `POST /api/index/rebuild`. Every run returns a report per field and query, and a failing query no longer stops the others.
- **API description for people and AI agents**: `GET /api` returns an OpenAPI 3.1 description of the whole API (JSON, YAML, or interactive documentation in a browser, served offline).
- **Useful search defaults**: A fresh Lookup finds documents without tuning (JSON results, 100 results, exact, prefix and fuzzy matching).

## Fixes

- **Config without fields**: A config without `lookupFields` made every search fail with 500. Searches now return results from the defined fields.

## Upgrade Note

- **Docker:** the image now runs `--data /data` and no longer reads `/resources/config.yml` by itself. Mount a directory at `/data` (configuration and index). To keep using a mounted 1.x config, pass the command `java -jar /opt/app/lookup.jar -c /resources/config.yml`; its `indexPath` is still used.
- **`-c` is deprecated.** It still works: if the data directory has no `config.yml`, the file is copied there (a 1.x config is translated with its old search behaviour), with a deprecation warning. After that `config.yml` is the configuration and `-c` is ignored. The new format has `dataSource`, `search` and `fields`, see `doc/server.md`.
- **Index requests no longer carry a `config`** (400). To migrate, move each query of the old indexer config into the `queries` of its field (`PUT /api/config/fields/{name}`), set the data source (`PUT /api/config/dataSource`), and run `POST /api/index/rebuild`. The first projected variable is now the document, the second the value; `documentVariable` is gone. See `doc/indexing.md`.
- **Only defined fields are searched.** Fields that exist only in the index are no longer searched; define them with `POST /api/config/fields`.
- **Rollback:** run 1.1.0 with its config file again; the index format is unchanged.
- The configuration endpoints are not authenticated: expose only `/api/search` publicly.

**Full Changelog**: https://github.com/dbpedia/dbpedia-lookup/compare/1.1.0...1.2.0
```
