# Spec Delta

## Purpose

Fills and maintains the Lucene index from the field definitions: reindexing and removing single documents, restricting runs to fields, rebuilding and clearing the index, and reporting what each run did.

## ADDED Requirements

### Requirement: Index run over the field definitions
`POST /api/index/run` SHALL run each query of the defined fields against its data source and write each binding as a value of that field on the document with the bound URI. The request SHALL accept `values` (document URIs) and `fields` (field names), each as a comma-separated form field. It SHALL NOT accept an indexer config.

#### Scenario: Run all fields for one document
- **WHEN** a client sends `POST /api/index/run` with `values=http://example.org/a`
- **THEN** Lookup runs the queries of all fields restricted to that URI and the document holds the values they return

#### Scenario: Old config field is rejected
- **WHEN** a client sends `POST /api/index/run` with a form field `config`
- **THEN** Lookup responds with 400 and an error message pointing to `/api/config/fields`

### Requirement: Unknown fields are rejected
If `fields` names a field that is not defined, Lookup SHALL respond with 400, name the unknown fields, and index nothing.

#### Scenario: Unknown field
- **WHEN** a client sends `POST /api/index/run` with `fields=label,nope` and `nope` is not defined
- **THEN** Lookup responds with 400 naming `nope`, and the index is unchanged

### Requirement: Reindexing replaces documents
Without `fields`, Lookup SHALL remove each document in `values` and rebuild it from all fields. With `fields`, Lookup SHALL remove only those fields from each document in `values` and refill them. A document or field value that the queries no longer return SHALL be gone afterwards.

#### Scenario: Removed value disappears
- **WHEN** document `a` has the `label` values `X` and `Y`, the data now only yields `X`, and a client runs `values=a`
- **THEN** document `a` has only the `label` value `X`

#### Scenario: Document without results disappears
- **WHEN** a client runs `values=a` and no query returns a binding for `a`
- **THEN** document `a` is no longer in the index

#### Scenario: Only named fields are replaced
- **WHEN** a client runs `values=a&fields=label`
- **THEN** the `label` values of `a` are replaced and all other fields of `a` are unchanged

### Requirement: Runs without values
Without `values`, a run SHALL cover all documents: with `fields` it SHALL replace those fields in all documents, without `fields` it SHALL behave like a rebuild.

#### Scenario: Refill one field everywhere
- **WHEN** a client runs `fields=label` without `values`
- **THEN** every document's `label` values are replaced by what the `label` queries return, and other fields are unchanged

### Requirement: Queries that cannot be restricted
When a run has `values`, a query without `#VALUES#` cannot be restricted to those documents. If its field is named in `fields`, Lookup SHALL respond with 400 and index nothing. If it only runs because `fields` is omitted, Lookup SHALL skip it, keep the values its field already has in those documents, and report a warning.

#### Scenario: Named field without placeholder
- **WHEN** field `type` has a query without `#VALUES#` and a client runs `values=a&fields=type`
- **THEN** Lookup responds with 400 naming the field and query position

#### Scenario: Unnamed field without placeholder
- **WHEN** field `type` has a query without `#VALUES#` and a client runs `values=a` without `fields`
- **THEN** Lookup skips that query, document `a` keeps its `type` values, and the run report contains a warning for it

### Requirement: Removing documents
`POST /api/index/delete` with `values` SHALL remove those documents from the index. `POST /api/index/clear` SHALL remove all documents. Neither SHALL change fields or settings.

#### Scenario: Remove one document
- **WHEN** a client sends `POST /api/index/delete` with `values=http://example.org/a`
- **THEN** a search no longer finds that document and other documents are unchanged

#### Scenario: Clear keeps the configuration
- **WHEN** a client sends `POST /api/index/clear`
- **THEN** the index has no documents and `GET /api/config/fields` returns the same fields as before

### Requirement: Rebuild
`POST /api/index/rebuild` SHALL remove all documents and run the queries of all fields without restriction.

#### Scenario: Rebuild after a type change
- **WHEN** a client changes the `type` of `label` and then sends `POST /api/index/rebuild`
- **THEN** all `label` values are stored with the new type

### Requirement: Several data sources in one run
A run SHALL open each data source that one of its queries needs once, and close it at the end. Values from different data sources SHALL be merged per document URI. A data source that cannot be opened SHALL fail only the queries that run against it, with the error in the report.

#### Scenario: Values from two data sources
- **WHEN** `label` is filled from `dbpedia` and `code` from `local`, and a client rebuilds the index
- **THEN** a document whose URI both return holds `label` and `code`, and the report names the data source of each query

### Requirement: Run report
Every run and rebuild SHALL log and return, as JSON, per field and per query (by position): the data source it ran against, the number of bindings, the duration and any error. A failing query SHALL NOT stop the other queries. If any query failed, the response SHALL mark the run as partially failed; if none did, as successful.

#### Scenario: Report for a successful run
- **WHEN** a run finishes and all queries succeed
- **THEN** the response lists each field and query with its binding count and duration, and the status is successful

#### Scenario: One failing query
- **WHEN** the endpoint rejects the second query of `label` and all other queries succeed
- **THEN** the other queries are indexed, the report contains the endpoint's error for `label[1]`, and the status is partially failed

### Requirement: Search sees the result
After a run, delete, clear or rebuild completes, the next search SHALL see its result.

#### Scenario: Search after reindex
- **WHEN** a run for document `a` completes
- **THEN** a search immediately after returns `a` with its new values

### Requirement: One index change at a time
Runs, deletes, clears and rebuilds SHALL be applied one after another. A request that arrives while another is in progress SHALL wait for it. Each run SHALL use the field definitions and settings that were active when it started.

#### Scenario: Two runs at once
- **WHEN** two clients start runs at the same time
- **THEN** one run completes before the other starts writing, and both succeed

#### Scenario: Field change during a run
- **WHEN** a client changes the queries of `label` while a run is in progress
- **THEN** the running run finishes with the old queries and the next run uses the new ones
