# Spec Delta

## Purpose

Defines how Lookup starts, where it keeps its configuration (`config.yml` in the data directory), how concurrent changes are handled, and how existing installations with a config file keep working.

## ADDED Requirements

### Requirement: Start without a config
Lookup SHALL start without any argument. It SHALL listen on port 8082 (or `-p`) and use the data directory `./data` (or `--data <dir>`), which holds the configuration file `config.yml` and the index directory `index`. Searching an empty index SHALL return `{"docs":[]}`.

#### Scenario: Plain start
- **WHEN** Lookup is started without arguments in an empty directory
- **THEN** it serves `/api/search`, `/api/config/fields` and `/api/config` on port 8082, `GET /api/config/fields` returns an empty list, a search returns `{"docs":[]}`, and no `config.yml` is written yet

#### Scenario: Container start
- **WHEN** the image is started without a command
- **THEN** Lookup runs with its data directory at `/data`

### Requirement: Startup options
Indexer tuning SHALL be set at startup only, through `--max-buffered-docs` and `--log-interval`. The XSLT template for XML results SHALL be set through `--format-template <file>`. None of these SHALL be changeable over HTTP.

#### Scenario: Buffered documents
- **WHEN** Lookup is started with `--max-buffered-docs 100000`
- **THEN** the index writer flushes after at most 100000 buffered documents

#### Scenario: XML template
- **WHEN** Lookup is started with `--format-template results.xsl` and a search requests `format=XML`
- **THEN** the XML result is transformed with that template

### Requirement: Configuration file
Lookup SHALL keep its configuration in a file named exactly `config.yml` directly in the data directory (no other file name is read), in YAML with the optional top-level keys `dataSources`, `search` and `fields`, each in the structure of the API. Lookup SHALL read the file at startup; without it, Lookup SHALL start with no data sources, default search settings and no fields. After a restart, fields, settings and their `ETag`s SHALL be the same as before.

#### Scenario: Restart keeps the configuration
- **WHEN** a client sets fields and settings and Lookup is restarted with the same data directory
- **THEN** `GET /api/config/fields` and `GET /api/config` return the same content and `ETag`s as before the restart

#### Scenario: File in the data directory
- **WHEN** Lookup starts with a `config.yml` in its data directory
- **THEN** the data sources, search settings and fields from the file are active

#### Scenario: File edited while stopped
- **WHEN** Lookup is stopped, `config.yml` is edited, and Lookup is started again
- **THEN** the edited configuration is active

#### Scenario: Clear keeps the configuration across restarts
- **WHEN** a client clears the index and Lookup is restarted
- **THEN** fields and settings are still defined

#### Scenario: Invalid file
- **WHEN** the file contains a field with an invalid query
- **THEN** Lookup does not start and logs the validation error

### Requirement: Invalid configuration file
An invalid `config.yml` SHALL stop the start with all validation errors. A key defined twice in the file SHALL stop the start. A file with the key `dataSource` (the single data source of an earlier 1.2 development version) SHALL stop the start with a message saying that it is now `dataSources`.

#### Scenario: Old single data source
- **WHEN** `config.yml` has the top-level key `dataSource`
- **THEN** Lookup does not start and the message names `dataSources`

### Requirement: Writing the configuration file
Every change over the API SHALL be written to `config.yml` before the request returns, as one atomic replacement, so that the file always holds a complete configuration. Lookup SHALL NOT create the file before the first change. If the file cannot be written, the request SHALL fail with 500 and the previous configuration SHALL stay active.

#### Scenario: Changes are written to the file
- **WHEN** a client creates a field and changes the search settings
- **THEN** `config.yml` in the data directory holds the field and the new search settings

#### Scenario: Write fails
- **WHEN** a client creates a field and `config.yml` cannot be written
- **THEN** Lookup responds with 500 and the field is not defined

### Requirement: Concurrent changes
Changes to the configuration SHALL be applied one at a time. A write request MAY carry `If-Match` with an `ETag`; if it does not match the `ETag` of the current resource, Lookup SHALL respond with 412 and change nothing. `If-Match: *` SHALL only require that the resource exists. Without `If-Match` the change SHALL be applied.

#### Scenario: Lost update prevented
- **WHEN** two clients read the same field and both send `PUT` with `If-Match` and the `ETag` they read
- **THEN** the first change is applied and the second gets 412 and changes nothing

#### Scenario: Current ETag
- **WHEN** a client sends `PUT` with `If-Match` and the current `ETag`
- **THEN** the change is applied

### Requirement: Create only
A `PUT` MAY carry `If-None-Match: *`; if the resource exists, Lookup SHALL respond with 412 and change nothing. Preconditions SHALL be checked in the same step as the change, so no other change can come between.

#### Scenario: Create only on an existing field
- **WHEN** a client sends `PUT /api/config/fields/label` with `If-None-Match: *` and `label` exists
- **THEN** Lookup responds with 412 and `label` is unchanged

### Requirement: Deprecated -c
`-c <file>` SHALL still be accepted and SHALL log a deprecation warning. If the data directory has no `config.yml`, Lookup SHALL read the file, translate it if it is a 1.x config, apply it and write it to `config.yml`. If `config.yml` exists, Lookup SHALL ignore `-c` and log that it was ignored.

#### Scenario: Copied to the data directory
- **WHEN** Lookup starts with `-c lookup.yml` and the data directory has no `config.yml`
- **THEN** the configuration from the file is active and written to `config.yml`

#### Scenario: Configuration file wins
- **WHEN** Lookup starts with `-c lookup.yml` and the data directory has a `config.yml`
- **THEN** the configuration from `config.yml` stays active and the log says `-c` was ignored

### Requirement: Reading the old config format
A configuration file (`config.yml` or a `-c` file) with top-level keys other than `dataSources`, `search` and `fields` SHALL be read as a 1.x config and translated: `lookupFields` into fields without queries, search values into `search`, and `indexPath`, `maxBufferedDocs`, `logInterval`, `formatTemplate` into startup options. Omitted values SHALL keep their 1.x defaults. Lookup SHALL log a deprecation warning.

#### Scenario: Existing installation starts
- **WHEN** Lookup is started with `-c /resources/config.yml` holding a 1.x config and a data directory without `config.yml`
- **THEN** Lookup starts, the fields and search settings from the file are active, and the log contains a deprecation warning

#### Scenario: Old config keeps its search behaviour
- **WHEN** a 1.x config defines `label` with weight 10, `exact: true` and type `string`
- **THEN** the translated field `label` has type `string`, weight 10, `exact` true and no queries

#### Scenario: Old config without fields
- **WHEN** a 1.x config has `indexPath` and search settings but no `lookupFields`
- **THEN** Lookup reads it as a 1.x config, with no fields

#### Scenario: Old defaults are kept
- **WHEN** a 1.x config leaves out a field's `weight` and the settings `format` and `maxResults`
- **THEN** the translated field has weight 0, and the search settings have `format` `XML`, `maxResults` 0, and 0 for boosts and fuzzy parameters, as Lookup 1.x used

#### Scenario: Old config with a mounted file still in place
- **WHEN** the image is started with the 1.x command `-c /resources/config.yml` and the file is mounted
- **THEN** Lookup reads it as described above
