# Lookup Server

Lookup is one HTTP server that holds a Lucene index, its configuration file, and the API to
search, configure and fill it. The complete API reference is served by Lookup itself:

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
docker run -p 8082:8082 -v $(pwd)/data:/data ghcr.io/dbpedia/lookup:latest
```

Everything Lookup keeps is in its data directory (`./data`, in the image `/data`):

```
data/
  config.yml   the configuration: fields, data source, search settings
  index/       the Lucene index
```

Without a `config.yml` Lookup has no fields, default search settings and no data source, and
searches return `{"docs":[]}` until something is indexed. To start from an example, copy it:
`cp examples/dbpedia.yml data/config.yml`.

| Option | Default | Meaning |
|---|---|---|
| `-p`, `--port <port>` | `8082` | HTTP port |
| `--data <dir>` | `./data` (image: `/data`) | Data directory with `config.yml` and `index/` |
| `-c`, `--config <file>` | — | Deprecated, see [below](#deprecated--c) |
| `--max-buffered-docs <n>` | Lucene's default | Flush the index writer after `n` buffered documents |
| `--log-interval <n>` | none | Log every `n`-th binding during index runs |
| `--format-template <file>` | — | XSLT template applied to `format=XML` search results |
| `-h`, `--home <dir>` | — | Directory with static files (e.g. `index.html`) served at `/` |
| `--help` | | Show the options |

Port, data directory and indexer tuning are startup options only; they cannot be changed over
HTTP.

## Configuration model

The configuration has three parts, all readable and changeable over HTTP and all in
`config.yml`:

* **fields** (`/api/config/fields`): what the index holds and how it is searched
* **dataSource** (`/api/config/dataSource`): where index runs read their data from
* **search** (`/api/config/search`): global search settings

**A configuration change only changes the configuration.** Nothing is indexed, removed or
marked. Search defaults and search settings apply from the next search request; a field's
`type` and `queries` and the data source apply to index runs started after the change. To apply
new queries or types to existing documents, run the index (see [indexing.md](./indexing.md)).

### The configuration file

`config.yml` in the data directory is the configuration. Lookup reads it at startup, and every
change over the API is written back to it before the request returns, so the file and the
running server always agree. Two ways to change the configuration, with the same result:

* over the API, while Lookup runs;
* by editing `config.yml` while Lookup is stopped, then starting it. Lookup only reads the file
  at startup: a hand edit while it runs is overwritten by the next change over the API.

The file is written in one step (a temporary file moved over it), so a crash never leaves half a
file. Comments in the file are not kept once Lookup rewrites it. If the file cannot be written
(for example a read-only directory), the change fails with 500 and nothing is changed. An
invalid file stops the start with all validation errors.

`GET /api/config` returns the same content as JSON. Clearing the index keeps the configuration;
backing up or moving the data directory moves both.

The file has the three parts, each optional:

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

See [examples/](../examples) for complete files.

### Concurrent changes

Changes run one at a time, so two requests at once never mix. To also prevent a lost update
(two clients read the same version, the second write silently overwrites the first), send the
`ETag` you read back in `If-Match`: if someone changed the resource in between, Lookup answers
412 and changes nothing. Read again and apply your change to the current version. For
`POST /api/config/fields`, use the `ETag` of `GET /api/config/fields`. Two Lookup processes
cannot share a data directory: the second one does not start, because the index is locked.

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
values are reset to their defaults). `GET /api/config` returns the whole configuration
(`dataSource`, `search` and `fields`), as in `config.yml`.

## Deprecated: `-c`

`-c <file>` is still accepted, for existing installations, and logs a deprecation warning. If the
data directory has no `config.yml` yet, the file is copied (translated, if it is a 1.x config)
to `config.yml`, and from then on Lookup reads and writes `config.yml`. If `config.yml` exists,
`-c` is ignored. Use `config.yml` instead.

### Lookup 1.x config files

A config file with other top-level keys (such as `lookupFields`, `indexPath`, `maxResults`) is
read as a Lookup 1.x server config and translated, with a deprecation warning:

* `lookupFields` become fields without queries, with their search values (an omitted `weight`
  stays 0, as in 1.x);
* the search values become the `search` block, with the 1.x defaults for omitted values
  (`format` `XML`, 0 for numbers);
* `indexPath`, `maxBufferedDocs`, `logInterval` and `formatTemplate` become startup options
  unless given on the command line (`indexPath` replaces `index/` in the data directory);
  static files are served from the config file's directory.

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
