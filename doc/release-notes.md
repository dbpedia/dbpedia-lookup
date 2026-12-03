# Release Notes

The notes of each GitHub release, newest first.

## 1.2.0

```markdown
# Lookup 1.2.0

## Features

- **Configure Lookup over HTTP**: Fields (type, search defaults and the SPARQL queries that fill them) are created, changed and removed with `/api/config/fields`; the data source and the search settings with `/api/config/dataSource` and `/api/config/search`. `GET /api/config` returns the whole configuration in the structure of a config file. A change only changes the configuration; it is stored inside the index directory and survives restarts. Lookup starts without a config file.
- **Index runs from the field definitions**: `POST /api/index/run` takes only `values` (document URIs) and `fields`. Reindexing replaces values, so values that are gone from the data disappear from the index. New: `POST /api/index/rebuild`. Every run returns a report per field and query, and a failing query no longer stops the others.
- **API description for people and AI agents**: `GET /api` returns an OpenAPI 3.1 description of the whole API (JSON, YAML, or interactive documentation in a browser, served offline).
- **Useful search defaults**: A fresh Lookup finds documents without tuning (JSON results, 100 results, exact, prefix and fuzzy matching).

## Fixes

- **Config without fields**: A config without `lookupFields` made every search fail with 500. Searches now return results from the defined fields.

## Upgrade Note

- **Docker:** the image now starts without a config and keeps index and configuration in `/index` (mount it). To keep using a mounted 1.x config, pass the command `java -jar /opt/app/lookup.jar -c /resources/config.yml`.
- **1.x config files** passed with `-c` still work: they are translated with their old search behaviour and a deprecation warning. The new format has `dataSource`, `search` and `fields`, see `doc/server.md`.
- **Index requests no longer carry a `config`** (400). To migrate, move each query of the old indexer config into the `queries` of its field (`PUT /api/config/fields/{name}`), set the data source (`PUT /api/config/dataSource`), and run `POST /api/index/rebuild`. The first projected variable is now the document, the second the value; `documentVariable` is gone. See `doc/indexing.md`.
- **Only defined fields are searched.** Fields that exist only in the index are no longer searched; define them with `POST /api/config/fields`.
- **Rollback:** run 1.1.0 with its config file again; the index format is unchanged.
- The configuration endpoints are not authenticated: expose only `/api/search` publicly.

**Full Changelog**: https://github.com/dbpedia/dbpedia-lookup/compare/1.1.0...1.2.0
```
