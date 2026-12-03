# Spec Delta

## Purpose

Holds the configuration that belongs to no single field: where index runs read their data from, and the global search settings. Clients read and change it over HTTP.

## ADDED Requirements

### Requirement: Settings structure
The settings SHALL consist of two blocks: `dataSource` and `search`. Together with the field definitions they form the configuration, whose parts SHALL be served below `/api/config`: `/api/config/dataSource`, `/api/config/search` and `/api/config/fields`. The configuration SHALL have the same structure in the HTTP API and in the startup config file.

#### Scenario: Whole configuration
- **WHEN** a client sends `GET /api/config`
- **THEN** the response has the keys `dataSource`, `search` and `fields` and no others

### Requirement: Data source
The `dataSource` block SHALL hold a `mode` of `sparql`, `tdb`, `tdb_build` or `memory`, and the values that mode needs: `sparqlEndpoint` for `sparql`; `tdbPath` for `tdb`; `tdbPath` and either `dataPath` or `collectionUri` for `tdb_build`; `dataPath` or `collectionUri` for `memory`.

#### Scenario: SPARQL data source
- **WHEN** a client sets the data source to mode `sparql` with `sparqlEndpoint: http://example.org/sparql`
- **THEN** later index runs send their queries to that endpoint

#### Scenario: Missing value for the mode
- **WHEN** a client sets mode `sparql` without `sparqlEndpoint`
- **THEN** Lookup responds with 400 and keeps the previous settings

### Requirement: Global search settings
The `search` block SHALL hold the search settings that belong to no field: `exactMatchBoost`, `prefixMatchBoost`, `fuzzyMatchBoost`, `fuzzyEditDistance`, `fuzzyPrefixLength`, `maxResults`, `maxResultsCap`, `minScore`, `format` and `boostFormula`.

#### Scenario: Unknown format
- **WHEN** a client sets `format` to a value other than `XML`, `JSON`, `JSON_FULL`, `JSON_RAW`
- **THEN** Lookup responds with 400

#### Scenario: Invalid boost formula
- **WHEN** a client sets a `boostFormula` that cannot be parsed
- **THEN** Lookup responds with 400 and keeps the previous settings

### Requirement: Settings defaults
Omitted search settings SHALL take defaults that give useful results: `exactMatchBoost` 10, `prefixMatchBoost` 7, `fuzzyMatchBoost` 1, `fuzzyEditDistance` 2, `fuzzyPrefixLength` 2, `maxResults` 100, `maxResultsCap` 0 (no cap), `minScore` 0, `format` `JSON`, no boost formula. Without a data source, settings SHALL be accepted, and index runs SHALL fail with 409 until one is set.

#### Scenario: Fresh settings find documents
- **WHEN** no search settings were ever set and a client searches for a term that is in the index
- **THEN** the search returns the matching documents as JSON

#### Scenario: Index run without data source
- **WHEN** no data source is set and a client starts an index run
- **THEN** Lookup responds with 409 and an error message saying that no data source is configured

### Requirement: Reading settings
`GET /api/config` SHALL return the whole configuration (both blocks and the field definitions); `GET /api/config/dataSource` and `GET /api/config/search` SHALL return one block each. Each response SHALL carry an `ETag` computed over a canonical form of what it returns.

#### Scenario: Read settings
- **WHEN** a client sends `GET /api/config`
- **THEN** Lookup responds with 200, the whole configuration as JSON and an `ETag`

#### Scenario: No write on the root
- **WHEN** a client sends `PUT /api/config`
- **THEN** Lookup responds with 405 and a message that names the endpoints of the single parts

#### Scenario: Read the data source
- **WHEN** a client sends `GET /api/config/dataSource`
- **THEN** Lookup responds with 200, the `dataSource` block as JSON and an `ETag`

### Requirement: Updating a settings block
`PUT /api/config/dataSource` and `PUT /api/config/search` SHALL each replace one block completely and leave the other unchanged. The body SHALL be YAML or JSON. An invalid block SHALL be rejected with 400 and the previous block SHALL stay active. Index path, port and indexer tuning SHALL NOT be part of the settings; a body that contains `indexPath` SHALL be applied without it and get a warning.

#### Scenario: Change the data source only
- **WHEN** a client sends `PUT /api/config/dataSource` with a new `sparqlEndpoint`
- **THEN** Lookup responds with 200, later index runs use the new endpoint, and the `search` block is unchanged

#### Scenario: Omitted search values are reset
- **WHEN** `maxResults` is 50 and a client sends `PUT /api/config/search` without `maxResults`
- **THEN** `maxResults` has its default afterwards

#### Scenario: Index path in the body
- **WHEN** a client sends `PUT /api/config/dataSource` with `indexPath: /elsewhere`
- **THEN** Lookup applies the data source, keeps its index location and the response contains a warning about `indexPath`

### Requirement: A settings change only changes the configuration
Changing the settings SHALL NOT index or remove anything. Search settings SHALL apply from the next search request; the data source SHALL apply to index runs started after the change. Per-request overrides of search settings (`maxResults`, `minScore`, `format`, boosts, fuzzy parameters) SHALL keep working, and `maxResultsCap` SHALL still cap `maxResults`.

#### Scenario: New default result count
- **WHEN** a client sets `maxResults` to 20 and then searches without `maxResults`
- **THEN** the search returns at most 20 documents

#### Scenario: Cap still applies to overrides
- **WHEN** `maxResultsCap` is 50 and a request sends `maxResults=500`
- **THEN** the search returns at most 50 documents
