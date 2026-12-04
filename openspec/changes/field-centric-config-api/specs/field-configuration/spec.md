# Spec Delta

## Purpose

Defines the fields of a Lookup index in one place: how each field is stored, how it is searched by default, and which SPARQL queries fill it. Clients read and change these definitions over HTTP.

## ADDED Requirements

### Requirement: Field definition
A field definition SHALL consist of a `type`, a `search` block with its default search behaviour, and a list `queries`. The `type` SHALL be one of `text`, `string`, `uri`, `ngram`, `numeric`, `time`, `geo`, `stored`, `stored_sorted`, `join`. The `search` block SHALL accept `weight`, `queryByDefault`, `required`, `exact`, `tokenize`, `allowPartialMatch`, `highlight` and `aliases`.

#### Scenario: Complete field is accepted
- **WHEN** a client sends `PUT /api/config/fields/label` with type `text`, a `search` block and one query
- **THEN** Lookup accepts the field and returns it unchanged on the next read

#### Scenario: Unknown type is rejected
- **WHEN** a client sends a field with type `fulltext`
- **THEN** Lookup responds with 400 and an error message naming the field and the type

#### Scenario: Omitted search values take defaults
- **WHEN** a client sends a field without `tokenize` in its `search` block
- **THEN** the field behaves as if `tokenize` were `true`, and every other omitted flag as `false`, `weight` as `1` and `aliases` as empty

### Requirement: Field names
A field SHALL have a unique name, which SHALL be its key in `fields` and the last segment of its path `/api/config/fields/{name}`, not a property of the definition. Names SHALL consist of letters, digits, `_`, `.` and `-`, starting with a letter or `_`.

#### Scenario: Invalid name
- **WHEN** a client sends `PUT /api/config/fields/1abc`
- **THEN** Lookup responds with 400 and no field is created

### Requirement: Queries return key and value by position
The `query` of each entry in `queries` SHALL be a SPARQL `SELECT` query that projects exactly two explicitly named variables. The first projected variable SHALL be the document URI, the second the field value. Variable names SHALL be free. `queries` SHALL always be a list; it MAY have a single entry or be empty.

#### Scenario: Free variable names
- **WHEN** a field has the query `SELECT ?thing ?name WHERE { ?thing skos:prefLabel ?name . #VALUES# }`
- **THEN** Lookup accepts it and treats `?thing` as the document and `?name` as the value

#### Scenario: Wildcard projection is rejected
- **WHEN** a field has a query `SELECT * WHERE { ?s rdfs:label ?l }`
- **THEN** Lookup responds with 400, because the order of the variables is not defined

#### Scenario: Wrong number of variables is rejected
- **WHEN** a field has a query that projects one or three variables
- **THEN** Lookup responds with 400 and an error message naming the field and the position of the query in its list

#### Scenario: Query that does not parse is rejected
- **WHEN** a field has a query with a SPARQL syntax error
- **THEN** Lookup responds with 400 and the parser's message

#### Scenario: Not a SELECT query
- **WHEN** a field has a `CONSTRUCT` or `ASK` query
- **THEN** Lookup responds with 400

### Requirement: Each query names its data source
Each entry in `queries` SHALL be an object with the SPARQL `query` and the name of the data source it runs against, `source`. `source` MAY be left out while at most one data source is defined; the query SHALL then run against that one. A query whose `source` names no defined data source, or that has no `source` while several data sources are defined, SHALL be rejected with 400 and an error that names the field, the query position and the defined data sources.

#### Scenario: Query names its data source
- **WHEN** a field has a query `{source: dbpedia, query: ...}` and a data source `dbpedia` is defined
- **THEN** Lookup accepts it, and index runs send that query to `dbpedia`

#### Scenario: Unknown data source
- **WHEN** a client sends `PUT /api/config/fields/label` with a query whose `source` is `nope` and no data source `nope` exists
- **THEN** Lookup responds with 400, the error names `label[0]` and `nope`, and `label` is unchanged

### Requirement: Short form of a query
In requests and in `config.yml`, a plain string SHALL be accepted as a query without `source`. Responses SHALL always use the object form.

#### Scenario: Query without source and one data source
- **WHEN** exactly one data source is defined and a field has a query given as a plain string
- **THEN** Lookup accepts it, returns it as an object with `query`, and index runs send the query to that data source

#### Scenario: Query without source and several data sources
- **WHEN** two data sources are defined and a client sends a field with a query without `source`
- **THEN** Lookup responds with 400 and the error names the defined data sources

### Requirement: Restricting queries to documents
A query MAY contain the placeholder `#VALUES#`. When an index run restricts documents, Lookup SHALL replace it with a `VALUES` clause on the query's first projected variable. A query without `#VALUES#` SHALL be accepted with a warning in the response, stating that it cannot be restricted to documents.

#### Scenario: Missing placeholder gives a warning
- **WHEN** a client sends a field whose query has no `#VALUES#`
- **THEN** Lookup accepts the field and the response contains a warning naming the field and the query position

### Requirement: Reading fields
`GET /api/config/fields` SHALL return all field definitions as a JSON object keyed by name, in the order they were defined; `GET /api/config/fields/{name}` SHALL return one. Both SHALL carry an `ETag` header computed over a canonical form of what they return, so the same definitions always give the same `ETag`.

#### Scenario: Read all fields
- **WHEN** a client sends `GET /api/config/fields`
- **THEN** Lookup responds with 200, a JSON object from each field name to its definition, and an `ETag`

#### Scenario: Unknown field
- **WHEN** a client sends `GET /api/config/fields/nope` and no field `nope` exists
- **THEN** Lookup responds with 404

#### Scenario: Stable ETag
- **WHEN** a client replaces `label` with the definition it already has
- **THEN** `GET /api/config/fields/label` and `GET /api/config/fields` return the same `ETag`s as before

### Requirement: Creating or replacing a field
`PUT /api/config/fields/{name}` SHALL create the field if it does not exist, responding with 201 and a `Location` header pointing to `/api/config/fields/{name}`, and otherwise replace its whole definition, responding with 200. A body that contains `name` SHALL be rejected with 400, because the name is in the path. An invalid field SHALL be rejected with 400, leaving the configuration unchanged.

#### Scenario: Create a field
- **WHEN** a client sends `PUT /api/config/fields/comment` with a valid field and no field `comment` exists
- **THEN** Lookup responds with 201, `Location: /api/config/fields/comment`, and `comment` is defined

#### Scenario: Replace a field
- **WHEN** a client sends `PUT /api/config/fields/label` with a new weight
- **THEN** Lookup responds with 200 and `label` has the new weight

#### Scenario: Omitted values are reset
- **WHEN** `label` has `highlight: true` and a client sends `PUT /api/config/fields/label` without `highlight`
- **THEN** `label` has `highlight` false afterwards

#### Scenario: Name in the body
- **WHEN** a client sends `PUT /api/config/fields/label` with `name` in the body
- **THEN** Lookup responds with 400 and `label` is unchanged

#### Scenario: Invalid replacement
- **WHEN** a client sends `PUT /api/config/fields/label` with a query that projects three variables
- **THEN** Lookup responds with 400 and the previous definition of `label` is still active

### Requirement: No POST on the field collection
`POST /api/config/fields` SHALL be answered with 405 and a message pointing to `PUT /api/config/fields/{name}`, because a field is always written at its own path.

#### Scenario: POST on the collection
- **WHEN** a client sends `POST /api/config/fields`
- **THEN** Lookup responds with 405 and the message names `PUT /api/config/fields/{name}`

### Requirement: Deleting a field
`DELETE /api/config/fields/{name}` SHALL remove one field. If it does not exist, Lookup SHALL respond with 404.

#### Scenario: Delete a field
- **WHEN** a client sends `DELETE /api/config/fields/comment`
- **THEN** Lookup responds with 204 and `comment` is no longer defined

#### Scenario: Delete unknown field
- **WHEN** a client sends `DELETE /api/config/fields/nope` and no field `nope` exists
- **THEN** Lookup responds with 404

### Requirement: A field change only changes the configuration
Changing, adding or deleting a field SHALL NOT index, remove or mark anything in the index. Search defaults SHALL apply from the next search request. `type` and `queries` SHALL apply to index runs started after the change.

#### Scenario: Changed weight applies immediately
- **WHEN** a client changes the `weight` of `label` and then searches
- **THEN** the search uses the new weight

#### Scenario: Changed queries leave the index as it is
- **WHEN** a client changes the `queries` of `label`
- **THEN** the documents in the index keep their current `label` values until an index run replaces them

#### Scenario: Deleted field leaves values in the index
- **WHEN** a client deletes the field `comment`
- **THEN** `comment` is no longer searched, and its stored values stay in the documents until they are reindexed

### Requirement: Search uses the field definitions
A search request SHALL query only defined fields, with their `search` defaults. The per-request overrides (`<field>Weight`, `<field>Required`, `<field>Exact`, `<field>Tokenize`, `<field>Highlight`, `<field>AllowPartialMatch`, `<field>Type`) and aliases SHALL keep working as before. Fields found in the index but not defined SHALL NOT be searched.

#### Scenario: Override per request
- **WHEN** `label` has weight 10 and a request sends `labelWeight=2`
- **THEN** this request uses weight 2 for `label`, and the next request without the parameter uses 10 again

#### Scenario: Undefined field in the index
- **WHEN** documents in the index have a field `legacy` that is not defined
- **THEN** a search for `legacy=foo` does not query that field

### Requirement: Concurrent changes and searches
Creating, replacing and deleting a field SHALL each be atomic. A search request SHALL use one consistent set of definitions from start to end, and SHALL NOT fail because the definitions change while it runs.

#### Scenario: Change during search
- **WHEN** a client replaces `label` while searches are running
- **THEN** every running search completes with either the old or the new definitions, never a mix, and none fails
