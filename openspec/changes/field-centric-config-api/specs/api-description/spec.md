# Spec Delta

## Purpose

Describes Lookup's whole HTTP API as an OpenAPI document that Lookup serves itself, written so that people and AI agents can discover, understand and call every endpoint without reading the source.

## ADDED Requirements

### Requirement: OpenAPI document at the API root
`GET /api` SHALL return an OpenAPI 3.1 document of the whole API, without authentication and with CORS allowed. `info.version` SHALL be the running Lookup version, and `servers` SHALL use a relative URL so the document works behind any host or proxy. There SHALL be no other URL for the document.

#### Scenario: Version matches
- **WHEN** Lookup 1.2.0 is running and a client sends `GET /api`
- **THEN** `info.version` in the document is `1.2.0`

#### Scenario: Valid document
- **WHEN** the document from `GET /api` is checked with an OpenAPI 3.1 validator
- **THEN** it has no errors

### Requirement: Content negotiation, JSON by default
`GET /api` SHALL pick the best match for the `Accept` header, honouring q-values: HTML for `text/html`, YAML for `application/yaml` or `application/vnd.oai.openapi`, JSON for `application/json`, `application/vnd.oai.openapi+json`, `*/*` or no `Accept` header. YAML and JSON SHALL have the same content. Responses SHALL carry `Vary: Accept`; an `Accept` header that allows none of these SHALL get 406.

#### Scenario: Default is JSON
- **WHEN** a client sends `GET /api` without an `Accept` header, or with `Accept: */*`
- **THEN** Lookup responds with 200 and `Content-Type: application/json`

#### Scenario: YAML on request
- **WHEN** a client sends `GET /api` with `Accept: application/yaml`
- **THEN** Lookup responds with 200, `Content-Type: application/yaml`, and the body parses to the same document as the JSON response

#### Scenario: Unsupported format
- **WHEN** a client sends `GET /api` with `Accept: image/png` only
- **THEN** Lookup responds with 406

### Requirement: HTML documentation for browsers
When HTML is the best match, `GET /api` SHALL return an interactive documentation page rendered from the same OpenAPI document, which lists all operations with their descriptions, parameters, schemas and examples and lets the user send requests from the page. The page and all its assets SHALL be served by Lookup itself, so it works without internet access and loads nothing from third parties.

#### Scenario: Browser opens the API root
- **WHEN** a browser sends `GET /api` with `Accept: text/html,application/xhtml+xml,*/*;q=0.8`
- **THEN** Lookup responds with 200, `Content-Type: text/html`, and the page shows every operation of the document

#### Scenario: Try a request
- **WHEN** a user opens `searchDocuments` on the page and sends it with `query=berlin`
- **THEN** the page shows the search response from the same Lookup

#### Scenario: No external requests
- **WHEN** the page is loaded in a browser without internet access
- **THEN** it renders completely, and the browser made no requests to hosts other than Lookup

### Requirement: Discoverable from every API response
Every response under `/api/*` SHALL carry the header `Link: </api>; rel="service-desc"`, so a client that only knows one endpoint finds the description.

#### Scenario: Link header
- **WHEN** a client sends any request under `/api/*`, for example `GET /api/search?query=x`
- **THEN** the response has the header `Link: </api>; rel="service-desc"`

### Requirement: Complete coverage
The document SHALL describe every endpoint Lookup serves under `/api`: search, refresh, fields, settings, index run, delete, clear, rebuild, and `GET /api` itself. The static assets of the HTML page are not API endpoints and SHALL NOT be listed. Every parameter, request body and response status an endpoint can return SHALL be in the document.

#### Scenario: No undocumented endpoint
- **WHEN** the routes registered in Lookup are compared with the paths and methods in the document
- **THEN** every route and method appears in the document, and every documented path and method exists

### Requirement: Descriptions written for agents
Every operation SHALL have a unique, verb-first `operationId` (e.g. `createField`, `runIndex`), a one-line `summary`, and a `description` that says when to use it, what it changes and what it does not change (e.g. that updating a field does not reindex). Every parameter and schema property SHALL have a description, and enums SHALL list and explain their values.

#### Scenario: Side effects stated
- **WHEN** an agent reads the description of `updateField`
- **THEN** it states that the change applies to later searches and index runs and that the index is not changed

#### Scenario: Unique operation ids
- **WHEN** the document is checked
- **THEN** every operation has an `operationId` and no two are the same

### Requirement: Examples for every request and response
Every request body SHALL have at least one complete example in JSON. Every documented response status SHALL have an example, including 400 errors with their `errors` and `warnings`. Examples SHALL be valid against their schemas.

#### Scenario: Create field example
- **WHEN** an agent reads `createField`
- **THEN** it finds a complete field example with `name`, `type`, `search` and `queries`, and examples for 201, 400 and 409

#### Scenario: Examples match schemas
- **WHEN** every example in the document is validated against its schema
- **THEN** none fails

### Requirement: Shared schemas
Field, search defaults, settings blocks, run report and error body SHALL each be defined once under `components/schemas` and referenced from the operations. The error body SHALL be one schema used by every 4xx response.

#### Scenario: One error schema
- **WHEN** the 400, 404 and 409 responses of all operations are inspected
- **THEN** they all reference the same error schema

### Requirement: Search parameters per field
The search operation SHALL document the fixed parameters (`query`, `join`, `format`, `maxResults`, `minScore`, boosts, fuzzy parameters) and SHALL explain the per-field parameters (`<field>`, `<field>Weight`, `<field>Required`, `<field>Exact`, `<field>Tokenize`, `<field>Highlight`, `<field>AllowPartialMatch`, `<field>Type`) in its description with a concrete example, and point to `listFields` to find the field names.

#### Scenario: Agent builds a filtered search
- **WHEN** an agent reads the search operation
- **THEN** it learns from the description and example that `?query=berlin&type=City&typeExact=true` searches all default fields for "berlin" and filters on the field `type`
