# Spec Delta

## Purpose

Describes Lookup's whole HTTP API as an OpenAPI document that Lookup serves itself, written so that people and AI agents can discover, understand and call every endpoint without reading the source.

## ADDED Requirements

### Requirement: Served OpenAPI document
Lookup SHALL serve an OpenAPI 3.1 document at `GET /api/openapi.json` and `GET /api/openapi.yaml`, without authentication and with CORS allowed. Both SHALL have the same content. `info.version` SHALL be the running Lookup version, and `servers` SHALL use a relative URL so the document works behind any host or proxy.

#### Scenario: JSON and YAML
- **WHEN** a client requests `/api/openapi.json` and `/api/openapi.yaml`
- **THEN** both respond with 200, `application/json` and `application/yaml` respectively, and parse to the same document

#### Scenario: Version matches
- **WHEN** Lookup 1.2.0 is running
- **THEN** `info.version` in the document is `1.2.0`

#### Scenario: Valid document
- **WHEN** the served document is checked with an OpenAPI 3.1 validator
- **THEN** it has no errors

### Requirement: Discoverable entry point
`GET /api` SHALL respond with JSON listing the Lookup version and links to the OpenAPI document and to each endpoint group (search, fields, settings, index). Every response under `/api` SHALL carry a `Link` header pointing to `/api/openapi.json` with `rel="service-desc"`.

#### Scenario: Entry point
- **WHEN** a client sends `GET /api`
- **THEN** the response contains the version and links to `/api/openapi.json`, `/api/search`, `/api/fields`, `/api/settings` and `/api/index`

#### Scenario: Link header
- **WHEN** a client sends any request under `/api`
- **THEN** the response has the header `Link: </api/openapi.json>; rel="service-desc"`

### Requirement: Complete coverage
The document SHALL describe every endpoint Lookup serves under `/api`: search, refresh, fields, settings, index run, delete, clear, rebuild, the entry point and the document itself. Every parameter, request body and response status an endpoint can return SHALL be in the document.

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
