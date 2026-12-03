# Spec Delta

## Purpose

Defines how Lookup starts, where it keeps its field definitions and settings, and how existing installations with a config file keep working.

## ADDED Requirements

### Requirement: Start without a config
Lookup SHALL start without any argument. It SHALL listen on port 8082 (or `-p`) and use the index directory `./index` (or `--index <path>`). Searching an empty index SHALL return `{"docs":[]}`.

#### Scenario: Plain start
- **WHEN** Lookup is started without arguments in an empty directory
- **THEN** it serves `/api/search`, `/api/config/fields` and `/api/config` on port 8082, `GET /api/config/fields` returns an empty list, and a search returns `{"docs":[]}`

#### Scenario: Container start
- **WHEN** the image is started without a command and without a mounted config
- **THEN** Lookup runs with its index at `/index`

### Requirement: Startup options
Indexer tuning SHALL be set at startup only, through `--max-buffered-docs` and `--log-interval`. The XSLT template for XML results SHALL be set through `--format-template <file>`. None of these SHALL be changeable over HTTP.

#### Scenario: Buffered documents
- **WHEN** Lookup is started with `--max-buffered-docs 100000`
- **THEN** the index writer flushes after at most 100000 buffered documents

#### Scenario: XML template
- **WHEN** Lookup is started with `--format-template results.xsl` and a search requests `format=XML`
- **THEN** the XML result is transformed with that template

### Requirement: Configuration is stored with the index
Lookup SHALL store the field definitions and settings inside the index directory, so that the index and its configuration are kept, moved and restored together. After a restart with the same index directory, fields, settings and their `ETag`s SHALL be the same as before.

#### Scenario: Restart keeps the configuration
- **WHEN** a client sets fields and settings and Lookup is restarted with the same index directory
- **THEN** `GET /api/config/fields` and `GET /api/config` return the same content and `ETag`s as before the restart

#### Scenario: Configuration without documents
- **WHEN** a client sets fields before any document was indexed and Lookup is restarted
- **THEN** the fields are still defined

#### Scenario: Clear keeps the configuration across restarts
- **WHEN** a client clears the index and Lookup is restarted
- **THEN** fields and settings are still defined

### Requirement: Initial configuration from a file
`-c <file>` SHALL read a YAML file with the optional top-level keys `dataSource`, `search` and `fields`, each in the format of the API. Lookup SHALL apply it only if the index holds no stored configuration, and otherwise keep the stored one and log that the file was ignored. An invalid file SHALL stop the start with an error message.

#### Scenario: Initial configuration for a new index
- **WHEN** Lookup starts with `-c lookup.yml` on an empty index directory
- **THEN** the data source, search settings and fields from the file are active and stored with the index

#### Scenario: Stored configuration wins
- **WHEN** Lookup starts with `-c lookup.yml` on an index that already holds a configuration
- **THEN** the stored configuration stays active and the log says the file was ignored

#### Scenario: Invalid file
- **WHEN** the file contains a field with an invalid query
- **THEN** Lookup does not start and logs the validation error

### Requirement: Reading the old config format
A `-c` file with top-level keys other than `dataSource`, `search` and `fields` SHALL be read as a 1.x config and translated: `lookupFields` into fields without queries, search values into `search`, and `indexPath`, `maxBufferedDocs`, `logInterval`, `formatTemplate` into startup options. Omitted values SHALL keep their 1.x defaults. Lookup SHALL log a deprecation warning and apply the result like a new-format file.

#### Scenario: Existing installation starts
- **WHEN** Lookup is started with `-c /resources/config.yml` holding a 1.x config and an empty index directory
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
