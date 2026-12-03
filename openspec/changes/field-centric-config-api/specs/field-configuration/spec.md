# Spec Delta

## Purpose

Defines the fields of a Lookup index in one place: how each field is stored, how it is searched by default, and which SPARQL queries fill it. Clients read and change these definitions over HTTP.

## ADDED Requirements

### Requirement: Field definition
A field SHALL consist of a unique `name`, a `type`, a `search` block with its default search behaviour, and a list `queries`. The `type` SHALL be one of `text`, `string`, `uri`, `ngram`, `numeric`, `time`, `geo`, `stored`, `stored_sorted`, `join`. The `search` block SHALL accept `weight`, `queryByDefault`, `required`, `exact`, `tokenize`, `allowPartialMatch`, `highlight` and `aliases`.

#### Scenario: Complete field is accepted
- **WHEN** a client sends a field with name `label`, type `text`, a `search` block and one query
- **THEN** Lookup accepts the field and returns it unchanged on the next read

#### Scenario: Unknown type is rejected
- **WHEN** a client sends a field with type `fulltext`
- **THEN** Lookup responds with 400 and an error message naming the field and the type

#### Scenario: Omitted search values take defaults
- **WHEN** a client sends a field without `tokenize` in its `search` block
- **THEN** the field behaves as if `tokenize` were `true`, and every other omitted flag as `false`, `weight` as `1` and `aliases` as empty

### Requirement: Queries return key and value by position
Each entry in `queries` SHALL be a SPARQL `SELECT` query that projects exactly two explicitly named variables. The first projected variable SHALL be the document URI, the second the field value. Variable names SHALL be free. `queries` SHALL always be a list; it MAY have a single entry or be empty.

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

### Requirement: Restricting queries to documents
A query MAY contain the placeholder `#VALUES#`. When an index run restricts documents, Lookup SHALL replace it with a `VALUES` clause on the query's first projected variable. A query without `#VALUES#` SHALL be accepted with a warning in the response, stating that it cannot be restricted to documents.

#### Scenario: Missing placeholder gives a warning
- **WHEN** a client sends a field whose query has no `#VALUES#`
- **THEN** Lookup accepts the field and the response contains a warning naming the field and the query position

### Requirement: Reading fields
`GET /api/config/fields` SHALL return all field definitions; `GET /api/config/fields/{name}` SHALL return one. Both SHALL carry an `ETag` header computed over a canonical form of what they return, so the same definitions always give the same `ETag`.

#### Scenario: Read all fields
- **WHEN** a client sends `GET /api/config/fields`
- **THEN** Lookup responds with 200, a JSON list of all fields and an `ETag`

#### Scenario: Unknown field
- **WHEN** a client sends `GET /api/config/fields/nope` and no field `nope` exists
- **THEN** Lookup responds with 404

#### Scenario: Stable ETag
- **WHEN** a client updates `label` with the definition it already has
- **THEN** `GET /api/config/fields/label` and `GET /api/config/fields` return the same `ETag`s as before

### Requirement: Creating a field
`POST /api/config/fields` SHALL create one field from the request body, which SHALL contain its `name`. The body SHALL be YAML or JSON. Lookup SHALL respond with 201 and a `Location` header pointing to `/api/config/fields/{name}`. If a field with that name exists, Lookup SHALL respond with 409. An invalid field SHALL be rejected with 400.

#### Scenario: Create a field
- **WHEN** a client sends `POST /api/config/fields` with a valid field `comment` and no field `comment` exists
- **THEN** Lookup responds with 201, `Location: /api/config/fields/comment`, and `comment` is defined

#### Scenario: Field exists
- **WHEN** a client sends `POST /api/config/fields` with a field `label` and `label` exists
- **THEN** Lookup responds with 409 and `label` is unchanged

#### Scenario: Missing name
- **WHEN** a client sends `POST /api/config/fields` with a body without `name`
- **THEN** Lookup responds with 400

### Requirement: Updating a field
`PUT /api/config/fields/{name}` SHALL replace the whole definition of an existing field with the request body. The body MAY omit `name`; if it contains a different `name`, Lookup SHALL respond with 400, because renaming is not supported. If the field does not exist, Lookup SHALL respond with 404. An invalid field SHALL be rejected with 400, leaving the field unchanged.

#### Scenario: Update a field
- **WHEN** a client sends `PUT /api/config/fields/label` with a new weight
- **THEN** Lookup responds with 200 and `label` has the new weight

#### Scenario: Omitted values are reset
- **WHEN** `label` has `highlight: true` and a client sends `PUT /api/config/fields/label` without `highlight`
- **THEN** `label` has `highlight` false afterwards

#### Scenario: Update unknown field
- **WHEN** a client sends `PUT /api/config/fields/nope` and no field `nope` exists
- **THEN** Lookup responds with 404 and no field is created

#### Scenario: Rename attempt
- **WHEN** a client sends `PUT /api/config/fields/label` with `name: title` in the body
- **THEN** Lookup responds with 400 and `label` is unchanged

#### Scenario: Invalid update
- **WHEN** a client sends `PUT /api/config/fields/label` with a query that projects three variables
- **THEN** Lookup responds with 400 and the previous definition of `label` is still active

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
Creating, updating and deleting a field SHALL each be atomic. A search request SHALL use one consistent set of definitions from start to end, and SHALL NOT fail because the definitions change while it runs.

#### Scenario: Change during search
- **WHEN** a client updates `label` while searches are running
- **THEN** every running search completes with either the old or the new definitions, never a mix, and none fails
