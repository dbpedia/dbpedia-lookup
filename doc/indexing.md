# Indexing

Lookup fills its index by running the SPARQL queries of the defined fields against the
configured data sources. Fields and data sources are set up as described in
[server.md](./server.md); the full API reference is at `GET /api`.

A Lucene index is a collection of documents. Each document has an `id` (the URI of the
resource) and fields with one or more values. A field's queries produce pairs of document URI
and value; the indexer writes each value into the field of that document.

## Field queries

Each entry in a field's `queries` is a SPARQL `SELECT` query that projects exactly two named
variables:

1. the **first** variable is the document URI,
2. the **second** is the value.

The variable names are free. A field can have several queries (for example one per source
property, or one per data source); their values are combined.

Each query runs against the data source named by its `source`. While there is only one data
source, `source` may be left out:

```yaml
fields:
  label:
    queries:
      - source: dbpedia
        query: "SELECT ?resource ?label WHERE { ?resource <http://www.w3.org/2000/01/rdf-schema#label> ?label . #VALUES# }"
      - source: local
        query: "SELECT ?resource ?label WHERE { ?resource <http://www.w3.org/2004/02/skos/core#prefLabel> ?label . #VALUES# }"
```

Documents are identified by their URI, so values from different data sources end up in the same
document when the URIs match.

```sparql
SELECT ?resource ?label WHERE {
  ?resource <http://www.w3.org/2000/01/rdf-schema#label> ?label .
  FILTER(lang(?label) = 'en')
  #VALUES#
}
```

Lookup checks the queries when a field is created or changed: it must parse, be a `SELECT`,
not use `*`, and project exactly two variables. Errors name the field and the position of the
query, e.g. `label[1]`.

### `#VALUES#`

`#VALUES#` is a SPARQL comment, so the query also runs as it is. When an index run is
restricted to some documents, Lookup replaces it with a `VALUES` clause on the first variable,
e.g. `VALUES ?resource { <http://dbpedia.org/resource/Berlin> }`. Put it inside the `WHERE`
block, after the triple patterns that bind the document variable.

A query without `#VALUES#` is accepted with a warning: it cannot be restricted to single
documents (see [Runs](#runs)).

In YAML (`config.yml`), quote queries or use a block scalar (`>` or `|`): a `#`
after a space starts a YAML comment and would cut off `#VALUES#` and everything after it.

### Values and types

Literal values are stored with their lexical form, URIs as they are. The field's `type` decides
how a value is stored (see [server.md](./server.md#field-types)). `numeric`, `time` and `geo`
keep one value per document; values that do not fit the type (e.g. `abc` for `numeric`) are
skipped and counted in the run report's warnings.

### Testing queries

Run each query against its data source before adding it, for a SPARQL endpoint for example in
its web interface. The result has two columns; the first becomes the document, the second the
value. Without `#VALUES#` replaced, the query returns all pairs, so add a `LIMIT` while testing.

## Runs

All index operations wait for each other: they run one at a time, in the order they arrive.
Each uses the configuration that was active when its request arrived; a field change during a
run applies to the next one. When an operation finishes, the next search sees its result.

Parameters are form fields (`application/x-www-form-urlencoded` or `multipart/form-data`) or
query parameters. Lists are comma-separated, or the parameter is repeated.

### `POST /api/index/run`

| `values` | `fields` | Effect |
|---|---|---|
| given | — | Each listed document is removed and rebuilt from all fields. A document for which no query returns anything is removed. |
| given | given | Only the named fields of the listed documents are replaced; their other fields stay. |
| — | given | The named fields are replaced in all documents; other fields stay. |
| — | — | Same as `rebuild`. |

```
# Reindex two documents
curl -X POST http://localhost:8082/api/index/run \
  --data-urlencode "values=http://dbpedia.org/resource/Berlin,http://dbpedia.org/resource/Leipzig"

# Refill the field label everywhere
curl -X POST http://localhost:8082/api/index/run -d fields=label
```

A value that the queries no longer return is gone afterwards: reindexing replaces values, it
does not add to them.

With `values`, a query without `#VALUES#` cannot be restricted:

* if its field is named in `fields`, the request is rejected with 400 and nothing is indexed;
* if `fields` is omitted, the query is skipped, its field keeps its values in those documents,
  and the report contains a warning.

Fields without queries are never emptied by a run, unless they are named in `fields`.

Rejected with 400, before anything is indexed: unknown field names, `values` that are not
absolute URIs, and the form field `config` of Lookup 1.x. Rejected with 409: no data source.

A data source that cannot be opened (for example an unreachable file) fails only the queries
that run against it; the report shows the error for each of them.

### `POST /api/index/rebuild`

Removes all documents and runs all queries without restriction. Use it to fill a new index and
after changing types or queries.

### `POST /api/index/delete`

Removes the documents listed in `values`. Response: `{"status":"success","documents":{"deleted":2}}`
(the number of documents that existed).

### `POST /api/index/clear`

Removes all documents. Fields and settings are kept, also across restarts.

## Run report

`run` and `rebuild` return (and log) what they did:

```json
{
  "status": "partial",
  "documents": { "written": 1250, "deleted": 3 },
  "fields": [
    { "name": "label", "queries": [
        { "query": 0, "source": "dbpedia", "bindings": 1250, "durationMs": 840 },
        { "query": 1, "source": "dbpedia", "bindings": 0, "durationMs": 12, "error": "QueryExceptionHTTP: Bad Request" } ] },
    { "name": "type", "queries": [ { "query": 0, "source": "dbpedia", "skipped": true, "bindings": 0, "durationMs": 0 } ] }
  ],
  "warnings": ["type[0]: skipped, the query has no #VALUES# and cannot be restricted to the run's documents; the field keeps its values in those documents"],
  "durationMs": 1320
}
```

* `status`: `success`, or `partial` if a query failed. A failing query does not stop the run;
  the other queries are indexed.
* `documents.written`: documents created or replaced; `documents.deleted`: documents removed
  because nothing was returned for them.
* per field and query (by position in `queries`): the data source it ran against, result rows
  written (`bindings`), duration, and the data source's error if it failed.

## Example

With [examples/ontology-files.yml](../examples/ontology-files.yml), which reads the ontology in
`examples/indexing/data` into memory:

```
mkdir -p data && cp examples/ontology-files.yml data/config.yml
java -jar lookup.jar --data ./data
curl -X POST http://localhost:8082/api/index/rebuild
curl "http://localhost:8082/api/search?query=biogas"
```

More examples: [dbpedia.yml](../examples/dbpedia.yml) (SPARQL endpoint, reindexing by
resource), [wikidata-people.yml](../examples/wikidata-people.yml) (`time` and `geo` fields),
[databus-collection.yml](../examples/databus-collection.yml) (`tdb_build` from a Databus
collection).

## Migrating from Lookup 1.x

The 1.x index request carried an indexer config (`indexMode`, `sparqlEndpoint`, `indexFields`).
It now lives in the Lookup configuration:

| 1.x indexer config | Now |
|---|---|
| `indexMode: INDEX_SPARQL_ENDPOINT`, `sparqlEndpoint` | a data source with `mode: sparql` and `sparqlEndpoint` |
| `indexMode: INDEX_ON_DISK`, `tdbPath` | a data source with `mode: tdb` and `tdbPath` |
| `indexMode: BUILD_AND_INDEX_ON_DISK` | a data source with `mode: tdb_build` |
| `indexMode: INDEX_IN_MEMORY` | a data source with `mode: memory` |
| `indexFields[].fieldName`, `query` | a field of that name with the query in `queries` |
| `indexFields[].documentVariable` | not needed: the first projected variable is the document |
| `indexFields[].type` | the field's `type` |
| form field `config` | removed; send only `values` and `fields` |

Add the data source with `PUT /api/config/dataSources/{name}`, create or replace the fields
with their queries with `PUT /api/config/fields/{name}`, then send index requests
with only `values` and `fields`. Alternatively, write the data source and the fields with their
queries into `config.yml` in the data directory while Lookup is stopped.

A 1.x server config passed with `-c` is copied (translated) to `config.yml` in the data
directory on the first start; after that, `config.yml` is the configuration and `-c` is ignored.
With Docker, mount a directory at `/data` to keep it.
