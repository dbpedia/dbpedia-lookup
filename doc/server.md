# Lookup Server

Lookup is one HTTP server that holds a Lucene index, its configuration, and the API to search,
configure and fill it. The complete API reference is served by Lookup itself:

* `GET /api` — the OpenAPI 3.1 description as JSON (`Accept: application/yaml` for YAML)
* open `http://localhost:8082/api` in a browser for interactive documentation where you can
  send requests

This page explains the concepts and the configuration. For indexing see [indexing.md](./indexing.md).

> **Security:** the configuration and index endpoints (`/api/config/fields`, `/api/config`,
> `/api/index/*`) are not authenticated. Do not make them publicly reachable; expose only
> `/api/search` (for example through a reverse proxy).

## Starting

Lookup starts without any argument:

```
java -jar lookup.jar
docker run -p 8082:8082 -v $(pwd)/index:/index ghcr.io/dbpedia/lookup:latest
```

It then has no fields, default search settings and no data source. Searches return
`{"docs":[]}` until something is indexed.

| Option | Default | Meaning |
|---|---|---|
| `-p`, `--port <port>` | `8082` | HTTP port |
| `--index <path>` | `./index` (image: `/index`) | Index directory. The configuration is stored inside it. |
| `-c`, `--config <file>` | — | Initial configuration for an index that has none yet (see below) |
| `--max-buffered-docs <n>` | Lucene's default | Flush the index writer after `n` buffered documents |
| `--log-interval <n>` | none | Log every `n`-th binding during index runs |
| `--format-template <file>` | — | XSLT template applied to `format=XML` search results |
| `-h`, `--home <dir>` | — | Directory with static files (e.g. `index.html`) served at `/` |
| `--help` | | Show the options |

Port, index location and indexer tuning are startup options only; they cannot be changed over
HTTP.

## Configuration model

The configuration has three parts, all readable and changeable over HTTP:

* **fields** (`/api/config/fields`): what the index holds and how it is searched
* **dataSource** (`/api/config/dataSource`): where index runs read their data from
* **search** (`/api/config/search`): global search settings

**A configuration change only changes the configuration.** Nothing is indexed, removed or
marked. Search defaults and search settings apply from the next search request; a field's
`type` and `queries` and the data source apply to index runs started after the change. To apply
new queries or types to existing documents, run the index (see [indexing.md](./indexing.md)).

The configuration is stored inside the index directory (in the Lucene commit data). After a
restart with the same `--index`, fields, settings and their `ETag`s are the same. Clearing the
index keeps the configuration. Backing up or moving the index directory moves the configuration
with it.

### Fields

```json
{
  "name": "label",
  "type": "text",
  "search": {
    "weight": 10,
    "queryByDefault": true,
    "highlight": true,
    "aliases": ["name"]
  },
  "queries": [
    "SELECT ?thing ?name WHERE { ?thing <http://www.w3.org/2000/01/rdf-schema#label> ?name . #VALUES# }"
  ]
}
```

* `name`: unique; letters, digits, `_`, `.`, `-`.
* `type`: how values are stored and matched, see [Field types](#field-types). Default `text`.
* `search`: default search behaviour, see [Search defaults](#search-defaults).
* `queries`: SPARQL queries that fill the field, see [indexing.md](./indexing.md). May be empty,
  for fields that are only searched (for example values written by an older Lookup).

The document URI is always stored in the field `id`. Define a field `id` (without queries) to
make it searchable, for example with `type: uri` and `exact: true`.

| Request | Effect |
|---|---|
| `GET /api/config/fields` | all fields, with `ETag` |
| `GET /api/config/fields/{name}` | one field, with `ETag`; 404 if unknown |
| `POST /api/config/fields` | create a field from the body (must contain `name`): 201 with `Location`; 409 if it exists; 400 if invalid |
| `PUT /api/config/fields/{name}` | replace a field completely (omitted values are reset to defaults): 200; 404 if unknown; 400 if invalid or renamed |
| `DELETE /api/config/fields/{name}` | remove a field: 204; 404 if unknown |

Bodies may be JSON or YAML. Invalid fields are rejected with all problems at once:

```json
{
  "errors": ["label[1]: the query must project exactly two variables (document, value), it projects 3"],
  "warnings": []
}
```

Successful writes return the stored field and warnings, for example about queries without
`#VALUES#`:

```
curl -X POST http://localhost:8082/api/config/fields -H 'Content-Type: application/json' \
  -d '{"name":"comment","queries":["SELECT ?s ?c WHERE { ?s <http://www.w3.org/2000/01/rdf-schema#comment> ?c . #VALUES# }"]}'
```

A deleted field is no longer searched; its values stay in the documents until they are
reindexed. Fields that exist in the index but are not defined are never searched.

### Search defaults

| Key | Default | Meaning |
|---|---|---|
| `weight` | `1` | Weight of matches in this field relative to other fields |
| `queryByDefault` | `false` | The `query` parameter searches this field |
| `required` | `false` | Documents must match in this field when it is searched |
| `exact` | `false` | Only exact term matches, no prefix or fuzzy matches |
| `tokenize` | `true` | Split the search text into words; `false` treats it as one term |
| `allowPartialMatch` | `false` | A match on some of the words is enough |
| `highlight` | `false` | Return highlighted values |
| `aliases` | `[]` | Other parameter names that search this field |

Each can be overridden per request, see [Searching](#searching).

### Field types

| Type | Stored and matched as |
|---|---|
| `text` | full text, split into words |
| `string` | one exact, case-sensitive term per value |
| `uri` | like `string`, for URIs |
| `ngram` | character n-grams (3 to 5), for substring and autocomplete search |
| `numeric` | a whole number (one per document), for range queries, sorting and the boost formula |
| `time` | an ISO 8601 date or date-time (one per document), for range queries |
| `geo` | a point, `lat,lon` or WKT `Point(lon lat)` (one per document), for distance queries |
| `stored` | returned in results, not searchable |
| `stored_sorted` | returned and sortable, not searchable |
| `join` | URIs of other documents, for the `join` search parameter |

A type change applies to values written afterwards; rebuild the index to convert existing
values.

### Data source

```json
{ "mode": "sparql", "sparqlEndpoint": "https://dbpedia.org/sparql" }
```

| `mode` | Needs | Reads from |
|---|---|---|
| `sparql` | `sparqlEndpoint` | a SPARQL endpoint |
| `tdb` | `tdbPath` | an existing TDB2 database |
| `tdb_build` | `tdbPath`, and `dataPath` or `collectionUri` | a TDB2 database that is cleared and loaded from the files at the start of every run |
| `memory` | `dataPath` or `collectionUri` | the files, loaded into memory for every run (small data only) |

`dataPath` is an RDF file or a directory of `.ttl`, `.nt`, `.n3` files on the Lookup host;
`collectionUri` is a Databus collection whose files are downloaded. Relative paths are resolved
against the working directory.

`GET /api/config/dataSource` returns it (404 until one is set);
`PUT /api/config/dataSource` replaces it. Index runs fail with 409 while no data source is set.

### Search settings

| Key | Default | Meaning |
|---|---|---|
| `exactMatchBoost` | `10` | Boost for exact term matches |
| `prefixMatchBoost` | `7` | Boost for prefix matches; 0 turns them off |
| `fuzzyMatchBoost` | `1` | Boost for fuzzy matches; 0 turns them off |
| `fuzzyEditDistance` | `2` | Edit distance of fuzzy matches (0 to 2) |
| `fuzzyPrefixLength` | `2` | Leading characters that must match exactly in fuzzy matches |
| `maxResults` | `100` | Results when a request does not say |
| `maxResultsCap` | `0` | Upper limit for `maxResults`, also for request values; 0 = none |
| `minScore` | `0` | Results with a lower score are left out |
| `format` | `JSON` | `JSON`, `JSON_RAW`, `JSON_FULL` or `XML` |
| `boostFormula` | none | Lucene expression over `score` and numeric fields, e.g. `score * ln(2 + population)` |

`GET /api/config/search` returns them; `PUT /api/config/search` replaces the block (omitted
values are reset to their defaults). `GET /api/config` returns the whole configuration (`dataSource`, `search`
and `fields`), in the structure of a `-c` file.

## Initial configuration file (`-c`)

`-c <file>` gives a new index its first configuration. The file has the same three parts as
the API, each optional:

```yaml
dataSource:
  mode: sparql
  sparqlEndpoint: https://dbpedia.org/sparql
search:
  maxResults: 20
fields:
  - name: label
    search:
      queryByDefault: true
    queries:
      # Quote queries or use a block scalar (">"): in YAML, a "#" after a space
      # starts a comment and would cut off the #VALUES# placeholder.
      - "SELECT ?s ?l WHERE { ?s <http://www.w3.org/2000/01/rdf-schema#label> ?l . #VALUES# }"
```

The file is applied only if the index holds no configuration yet; otherwise the stored
configuration stays active and the log says the file was ignored. An invalid file stops the
start with the validation errors. See [examples/](../examples) for complete files.

### Lookup 1.x config files

A `-c` file with other top-level keys (such as `lookupFields`, `indexPath`, `maxResults`) is
read as a Lookup 1.x server config and translated, with a deprecation warning:

* `lookupFields` become fields without queries, with their search values (an omitted `weight`
  stays 0, as in 1.x);
* the search values become the `search` block, with the 1.x defaults for omitted values
  (`format` `XML`, 0 for numbers);
* `indexPath`, `maxBufferedDocs`, `logInterval` and `formatTemplate` become startup options
  unless given on the command line; static files are served from the config file's directory.

Existing installations therefore start and search as before. To fill the fields with the new
indexer, add `queries` to them (`PUT /api/config/fields/{name}`) and set a data source.

## Searching

`GET /api/search` (or `POST` with a form body) searches the defined fields.

| Parameter | Meaning |
|---|---|
| `query` | Search text for all fields with `queryByDefault` |
| `<field>` | Search text for one field (or one of its aliases) |
| `<field>Weight`, `<field>Required`, `<field>Exact`, `<field>Tokenize`, `<field>Highlight`, `<field>AllowPartialMatch` | Override the field's search defaults for this request |
| `<field>Type` | Search the field as `numeric`, `time` or `geo` |
| `join` | A `join` field: return the documents whose join values point to the matches |
| `format`, `maxResults`, `minScore`, `exactMatchBoost`, `prefixMatchBoost`, `fuzzyMatchBoost`, `fuzzyEditDistance`, `fuzzyPrefixLength` | Override the search settings (`maxResults` is capped by `maxResultsCap`) |

Example: `GET /api/search?query=berlin&type=City&typeExact=true&typeRequired=true` searches all
default fields for "berlin" and only returns documents whose `type` is exactly `City`. To match
a complete `string` value with spaces, add `<field>Tokenize=false`.

Result (`format=JSON`):

```json
{"docs":[{"id":["http://dbpedia.org/resource/Berlin"],"label":["<B>Berlin</B>"],"score":["86.4"]}]}
```

`JSON_RAW` omits highlighting, `JSON_FULL` returns each value as `{"value": ..., "highlight": ...}`,
`XML` returns XML, transformed with `--format-template` if given.

`POST /api/search/refresh` reopens the searchers; only needed if the index files were changed
from outside, since index operations refresh by themselves.
