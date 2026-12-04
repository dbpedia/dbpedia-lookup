# Lookup Server

Lookup is one HTTP server that holds a Lucene index, its configuration file, and the API to
search, configure and fill it. The complete API reference is served by Lookup itself:

* `GET /api` — the OpenAPI 3.1 description as JSON (`Accept: application/yaml` for YAML)
* open `http://localhost:8082/api` in a browser for interactive documentation where you can
  send requests

This page explains the concepts and the configuration. For indexing see [indexing.md](./indexing.md).

> **Security:** the configuration and index endpoints (`/api/config/*`, `/api/index/*`) are not authenticated. Do not make them publicly reachable; expose only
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
  config.yml   the configuration: data sources, search settings, fields
  index/       the Lucene index
```

The configuration file must be called exactly `config.yml` and sit directly in the data
directory: `./data/config.yml`, in the image `/data/config.yml`. Lookup reads no other file
name (not `config.yaml`, not `dbpedia.yml`), so rename an example when you copy it.

Without a `config.yml` Lookup has no data sources, default search settings and no fields, and
searches return `{"docs":[]}` until something is indexed. To start from an example, copy it
under that name: `cp examples/dbpedia.yml data/config.yml`. Or send it to a running Lookup:
`PUT /api/config` (see [below](#the-configuration-file)).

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

* **dataSources** (`/api/config/dataSources/{name}`): where index runs read their data from,
  by a name of your choice
* **search** (`/api/config/search`): global search settings
* **fields** (`/api/config/fields/{name}`): what the index holds, how it is filled and how it
  is searched

The paths mirror the file: `/api/config/fields/label` is `fields.label` in `config.yml`.
Request bodies are JSON (`Content-Type: application/json`, otherwise 415); the file is YAML.

**A configuration change only changes the configuration.** Nothing is indexed, removed or
marked. Search defaults and search settings apply from the next search request; a field's
`type` and `queries` and the data sources apply to index runs started after the change. To apply
new queries or types to existing documents, run the index (see [indexing.md](./indexing.md)).

### The configuration file

`config.yml` in the data directory is the configuration. Lookup reads it at startup, and every
change over the API is written back to it before the request returns, so the file and the
running server always agree. Three ways to change the configuration, with the same result:

* the whole configuration at once, while Lookup runs: `PUT /api/config` with the content of a
  configuration file, as YAML or JSON;
* one part at a time over the API, while Lookup runs (data sources, search settings, fields);
* by editing `config.yml` while Lookup is stopped, then starting it. Lookup only reads the file
  at startup: a hand edit while it runs is overwritten by the next change over the API.

To set up a running Lookup from an example in one request:

```
curl -X PUT http://localhost:8082/api/config -H 'Content-Type: application/yaml' \
  --data-binary @examples/dbpedia.yml
```

`PUT /api/config` replaces everything: parts left out of the body become empty (data sources,
fields) or take their defaults (search settings). The body is validated as a whole; if it is
invalid (400), the previous configuration stays. Use `--data-binary`, not `-d`: `-d` removes
the line breaks that YAML needs. Nothing is indexed; run `POST /api/index/rebuild` afterwards.
The response is `{"configuration": ..., "warnings": [...]}` with an `ETag`, and `If-Match`
works as for the other parts.

The file is written in one step (a temporary file moved over it), so a crash never leaves half a
file. Comments in the file are not kept once Lookup rewrites it. If the file cannot be written
(for example a read-only directory), the change fails with 500 and nothing is changed. An
invalid file stops the start with all validation errors.

`GET /api/config` returns the same content as JSON. Clearing the index keeps the configuration;
backing up or moving the data directory moves both.

The file has the three parts, each optional:

```yaml
dataSources:
  dbpedia:
    mode: sparql
    sparqlEndpoint: https://dbpedia.org/sparql
search:
  maxResults: 20
fields:
  label:
    search:
      queryByDefault: true
    queries:
      # Quote queries or use a block scalar (">"): in YAML, a "#" after a space
      # starts a comment and would cut off the #VALUES# placeholder.
      - "SELECT ?s ?l WHERE { ?s <http://www.w3.org/2000/01/rdf-schema#label> ?l . #VALUES# }"
```

With one data source a query needs no `source`. With several, each query names the one it runs
against, see [Data sources](#data-sources).

See [examples/](../examples) for complete files.

### Concurrent changes

Changes run one at a time, so two requests at once never mix. To also prevent a lost update
(two clients read the same version, the second write silently overwrites the first), send the
`ETag` you read back in `If-Match`: if someone changed the resource in between, Lookup answers
412 and changes nothing. Read again and apply your change to the current version.
`If-None-Match: *` on a `PUT` only creates: if the field or data source already exists, Lookup
answers 412 and changes nothing. Two Lookup processes
cannot share a data directory: the second one does not start, because the index is locked.

### Fields

`PUT /api/config/fields/label`:

```json
{
  "type": "text",
  "search": {
    "weight": 10,
    "queryByDefault": true,
    "highlight": true,
    "aliases": ["name"]
  },
  "queries": [
    {
      "source": "dbpedia",
      "query": "SELECT ?thing ?name WHERE { ?thing <http://www.w3.org/2000/01/rdf-schema#label> ?name . #VALUES# }"
    }
  ]
}
```

* The name is in the path (and the key in `config.yml`), not in the body: letters, digits,
  `_`, `.`, `-`, starting with a letter or `_`. A body with `name` is rejected with 400.
* `type`: how values are stored and matched, see [Field types](#field-types). Default `text`.
* `search`: default search behaviour, see [Search defaults](#search-defaults).
* `queries`: SPARQL queries that fill the field, each with the data source it runs against
  (`source`), see [indexing.md](./indexing.md). While there is only one data source, `source`
  may be left out, and a query may be given as a plain string. May be empty, for fields that
  are only searched (for example values written by an older Lookup).

The document URI is always stored in the field `id`. Define a field `id` (without queries) to
make it searchable, for example with `type: uri` and `exact: true`.

| Request | Effect |
|---|---|
| `GET /api/config/fields` | all fields by name, with `ETag` |
| `GET /api/config/fields/{name}` | one field, with `ETag`; 404 if unknown |
| `PUT /api/config/fields/{name}` | create the field (201 with `Location`) or replace it completely (200; omitted values are reset to defaults); 400 if invalid or a query names an unknown data source |
| `DELETE /api/config/fields/{name}` | remove a field: 204; 404 if unknown |

Invalid fields are rejected with all problems at once:

```json
{
  "errors": ["label[1]: the query must project exactly two variables (document, value), it projects 3"],
  "warnings": []
}
```

Successful writes return the stored field and warnings, for example about queries without
`#VALUES#`:

```
curl -X PUT http://localhost:8082/api/config/fields/comment -H 'Content-Type: application/json' \
  -d '{"queries":["SELECT ?s ?c WHERE { ?s <http://www.w3.org/2000/01/rdf-schema#comment> ?c . #VALUES# }"]}'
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

### Data sources

A data source has a name of your choice. `PUT /api/config/dataSources/dbpedia`:

```json
{
  "mode": "sparql",
  "sparqlEndpoint": "https://dbpedia.org/sparql"
}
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

| Request | Effect |
|---|---|
| `GET /api/config/dataSources` | all data sources by name, with `ETag` |
| `GET /api/config/dataSources/{name}` | one data source, with `ETag`; 404 if unknown |
| `PUT /api/config/dataSources/{name}` | create (201 with `Location`) or replace (200) it; 400 if invalid; 409 if it would leave queries without `source` ambiguous |
| `DELETE /api/config/dataSources/{name}` | remove it: 204; 404 if unknown; 409 while a query runs against it |

Several data sources can fill the same index, even the same field: each query of a field names
its data source with `source`, and values from all of them are merged per document URI. For
example labels from DBpedia and codes from a local file:

```yaml
dataSources:
  dbpedia:
    mode: sparql
    sparqlEndpoint: https://dbpedia.org/sparql
  local:
    mode: memory
    dataPath: ./codes.ttl
fields:
  label:
    type: text
    search:
      queryByDefault: true
      weight: 10
    queries:
      - source: dbpedia
        query: "SELECT ?s ?l WHERE { ?s <http://www.w3.org/2000/01/rdf-schema#label> ?l . #VALUES# }"
  code:
    # string: one exact term, so it is searched with exact and without tokenizing
    type: string
    search:
      queryByDefault: true
      weight: 5
      exact: true
      tokenize: false
    queries:
      - source: local
        query: "SELECT ?s ?c WHERE { ?s <http://example.org/code> ?c . #VALUES# }"
```

A query without `source` runs against the only data source; once there are several, Lookup
refuses a second data source (409) until those queries name theirs. Index runs fail with 409
while no data source is set.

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
(`dataSources`, `search` and `fields`), as in `config.yml`; `PUT /api/config` replaces it as a
whole (see [The configuration file](#the-configuration-file)).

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
indexer, add a data source (`PUT /api/config/dataSources/{name}`) and `queries` to the fields
(`PUT /api/config/fields/{name}`).

A file written by an earlier 1.2 development version with a single `dataSource` key is refused
at startup with a hint: rename it to `dataSources` and put the data source under a name.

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
