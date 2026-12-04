# Release Notes

The notes of each GitHub release, newest first.

## 1.2.0

```markdown
# Lookup 1.2.0

## Features

- **Configure Lookup over HTTP**: Send a whole configuration file with `PUT /api/config` (YAML or JSON), or create, change and delete single data sources and fields under `/api/config`. Every change is saved to `data/config.yml`, which Lookup reads at startup.
- **Several data sources**: Each query names its data source, so one index can combine, for example, DBpedia labels with codes from a local file.
- **Simpler index runs**: `POST /api/index/run` takes only resources and fields; the queries come from the field definitions. New: `POST /api/index/rebuild`. Each run reports per query, and a failing query no longer stops the others.
- **API documentation**: `GET /api` describes the whole API (OpenAPI 3.1), as interactive documentation in a browser.
- **Works without tuning**: A fresh Lookup finds documents with exact, prefix and fuzzy matching.

## Fixes

- **Config without fields**: Searches no longer fail with 500 when the config defines no fields.

## Upgrade Note

- **Docker**: Mount a directory at `/data` for configuration and index. The image no longer reads `/resources/config.yml`.
- **1.x config files**: `-c config.yml` still works and is copied to `data/config.yml` once, with a deprecation warning.
- **Index requests**: They no longer carry a `config` (400). Move the queries into the fields, see [Migrating from Lookup 1.x](https://github.com/dbpedia/dbpedia-lookup/blob/1.2.0/doc/indexing.md#migrating-from-lookup-1x).
- **Only defined fields are searched**: Define fields that exist only in the index with `PUT /api/config/fields/{name}`.
- **Security**: The configuration endpoints are not authenticated. Expose only `/api/search` publicly.
- **Rollback**: Run 1.1.0 with its old config file; the index format is unchanged.

**Full Changelog**: https://github.com/dbpedia/dbpedia-lookup/compare/1.1.0...1.2.0
```
