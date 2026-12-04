# Spec Delta

## Purpose

Holds the configuration that belongs to no single field: the data sources index runs read from, and the global search settings. Clients read and change it over HTTP.

## ADDED Requirements

### Requirement: Configuration structure
The configuration SHALL consist of three parts: `dataSources`, a map from a name to a data source; `search`, the global search settings; and `fields`, a map from a name to a field definition. Its parts SHALL be served below `/api/config`, with paths that mirror the structure: `/api/config/dataSources/{name}`, `/api/config/search` and `/api/config/fields/{name}`. The configuration SHALL have the same structure in the HTTP API and in `config.yml`.

#### Scenario: Whole configuration
- **WHEN** a client sends `GET /api/config`
- **THEN** the response has the keys `dataSources`, `search` and `fields` and no others

### Requirement: JSON request bodies
Request bodies of the configuration endpoints SHALL be JSON (`Content-Type: application/json` or a `+json` type); `PUT /api/config` SHALL also accept YAML (`application/yaml`, `application/x-yaml`, `text/yaml`, `text/x-yaml` or a `+yaml` type). Another content type SHALL be rejected with 415. A JSON object with a duplicate key SHALL be rejected with 400. In both cases nothing SHALL be changed.

#### Scenario: Not JSON
- **WHEN** a client sends `PUT /api/config/fields/label` with `Content-Type: application/yaml`
- **THEN** Lookup responds with 415 and `label` is unchanged

#### Scenario: Duplicate key
- **WHEN** a client sends a JSON body with the key `type` twice
- **THEN** Lookup responds with 400

### Requirement: Data sources
Each data source SHALL have a name of the same form as a field name and hold a `mode` of `sparql`, `tdb`, `tdb_build` or `memory`, and the values that mode needs: `sparqlEndpoint` for `sparql`; `tdbPath` for `tdb`; `tdbPath` and either `dataPath` or `collectionUri` for `tdb_build`; `dataPath` or `collectionUri` for `memory`. Unknown properties SHALL be rejected with 400. There MAY be any number of data sources; each field query SHALL name the one it runs against (see field-configuration).

#### Scenario: SPARQL data source
- **WHEN** a client defines the data source `dbpedia` with mode `sparql` and `sparqlEndpoint: http://example.org/sparql`
- **THEN** later index runs send the queries that name `dbpedia` to that endpoint

#### Scenario: Missing value for the mode
- **WHEN** a client sets mode `sparql` without `sparqlEndpoint`
- **THEN** Lookup responds with 400 and keeps the previous data sources

#### Scenario: Two data sources fill one index
- **WHEN** a field `label` has a query against `dbpedia` and a field `code` a query against `local`, and a client rebuilds the index
- **THEN** documents whose URIs both return values hold `label` and `code`

### Requirement: Global search settings
The `search` block SHALL hold the search settings that belong to no field: `exactMatchBoost`, `prefixMatchBoost`, `fuzzyMatchBoost`, `fuzzyEditDistance`, `fuzzyPrefixLength`, `maxResults`, `maxResultsCap`, `minScore`, `format` and `boostFormula`.

#### Scenario: Unknown format
- **WHEN** a client sets `format` to a value other than `XML`, `JSON`, `JSON_FULL`, `JSON_RAW`
- **THEN** Lookup responds with 400

#### Scenario: Invalid boost formula
- **WHEN** a client sets a `boostFormula` that cannot be parsed
- **THEN** Lookup responds with 400 and keeps the previous settings

### Requirement: Settings defaults
Omitted search settings SHALL take defaults that give useful results: `exactMatchBoost` 10, `prefixMatchBoost` 7, `fuzzyMatchBoost` 1, `fuzzyEditDistance` 2, `fuzzyPrefixLength` 2, `maxResults` 100, `maxResultsCap` 0 (no cap), `minScore` 0, `format` `JSON`, no boost formula. Without a data source, the configuration SHALL be accepted, and index runs SHALL fail with 409 until one is defined.

#### Scenario: Fresh settings find documents
- **WHEN** no search settings were ever set and a client searches for a term that is in the index
- **THEN** the search returns the matching documents as JSON

#### Scenario: Index run without data source
- **WHEN** no data source is set and a client starts an index run
- **THEN** Lookup responds with 409 and an error message saying that no data source is configured

### Requirement: Reading the configuration
`GET /api/config` SHALL return the whole configuration; `GET /api/config/dataSources` SHALL return all data sources keyed by name, `GET /api/config/dataSources/{name}` one data source (404 if unknown), and `GET /api/config/search` the search settings. Each response SHALL carry an `ETag` computed over a canonical form of what it returns.

#### Scenario: Read the configuration
- **WHEN** a client sends `GET /api/config`
- **THEN** Lookup responds with 200, the whole configuration as JSON and an `ETag`

#### Scenario: Read one data source
- **WHEN** a client sends `GET /api/config/dataSources/dbpedia`
- **THEN** Lookup responds with 200, that data source as JSON and an `ETag`

### Requirement: Replacing the whole configuration
`PUT /api/config` SHALL replace the whole configuration with the body, in the structure of `config.yml`. Parts left out SHALL become empty (`dataSources`, `fields`) or take their defaults (`search`). The body SHALL be validated as a whole; if it is invalid, Lookup SHALL respond with 400 and keep the previous configuration. On success Lookup SHALL respond with 200, `{"configuration": ..., "warnings": [...]}` and an `ETag`, and write the configuration to `config.yml`. `If-Match` SHALL work as for the single parts. Nothing SHALL be indexed.

#### Scenario: Set up from a configuration file
- **WHEN** a client sends `PUT /api/config` with `Content-Type: application/yaml` and the content of `examples/dbpedia.yml`
- **THEN** Lookup responds with 200, `GET /api/config` returns that configuration, and `config.yml` in the data directory holds it

#### Scenario: Replace everything
- **WHEN** a field `label` and a data source exist and a client sends `PUT /api/config` with only a field `title`
- **THEN** Lookup responds with 200, the only field is `title`, there are no data sources, and the search settings are the defaults

#### Scenario: Invalid whole configuration
- **WHEN** a client sends `PUT /api/config` with a query that names an unknown data source
- **THEN** Lookup responds with 400 and the previous configuration is unchanged

### Requirement: Creating, replacing and deleting a data source
`PUT /api/config/dataSources/{name}` SHALL create the data source (201 with `Location`) or replace it completely (200), with the same rules for the body, `If-Match` and `If-None-Match` as for fields. `DELETE /api/config/dataSources/{name}` SHALL remove it with 204, or respond with 404 if it does not exist.

#### Scenario: Replace the data source only
- **WHEN** a client sends `PUT /api/config/dataSources/dbpedia` with a new `sparqlEndpoint`
- **THEN** Lookup responds with 200, later index runs use the new endpoint, and the other parts are unchanged

### Requirement: Data sources in use
A change that would leave a field query without a data source SHALL be rejected with 409 and leave the configuration unchanged: deleting a data source that a query names, deleting the only data source while queries without `source` exist, or adding a second data source while queries without `source` exist.

#### Scenario: Data source in use
- **WHEN** a query of `label` names `dbpedia` and a client sends `DELETE /api/config/dataSources/dbpedia`
- **THEN** Lookup responds with 409, the error names `label`, and `dbpedia` is still defined

#### Scenario: Second data source with queries without source
- **WHEN** one data source is defined, a field has a query without `source`, and a client defines a second data source
- **THEN** Lookup responds with 409 and the error asks to name the source of that query

### Requirement: Updating the search settings
`PUT /api/config/search` SHALL replace the search settings completely and leave the other parts unchanged. An invalid block SHALL be rejected with 400 and the previous block SHALL stay active. Index path, port and indexer tuning SHALL NOT be part of the configuration.

#### Scenario: Omitted search values are reset
- **WHEN** `maxResults` is 50 and a client sends `PUT /api/config/search` without `maxResults`
- **THEN** `maxResults` has its default afterwards

### Requirement: A settings change only changes the configuration
Changing the settings SHALL NOT index or remove anything. Search settings SHALL apply from the next search request; the data sources SHALL apply to index runs started after the change. Per-request overrides of search settings (`maxResults`, `minScore`, `format`, boosts, fuzzy parameters) SHALL keep working, and `maxResultsCap` SHALL still cap `maxResults`.

#### Scenario: New default result count
- **WHEN** a client sets `maxResults` to 20 and then searches without `maxResults`
- **THEN** the search returns at most 20 documents

#### Scenario: Cap still applies to overrides
- **WHEN** `maxResultsCap` is 50 and a request sends `maxResults=500`
- **THEN** the search returns at most 50 documents
