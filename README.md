# DBpedia Lookup - Generic RDF Indexer & Searcher

## About

The DBpedia Lookup can be used to index and search the contents of RDF files or databases. 

The search engine is based on the Lucene framework. RDF parsing and SPARQL querying is utilizing the Apache Jena framework, thus supporting a wide range of RDF formats.

## How does it work?

The general idea behind this indexer is leveraging the power of the SPARQL query language to select specific key-value pairs from a knowledge graph and add them to a inverse index. A user can then search over values and quickly retreive associated keys using fuzzy matching.

In order to create a meaningful index structure, it is important to have a rough understanding of the knowledge graph being indexed and to design the SPARQL queries accordingly.

A Lucene index can be understood as a collection of documents. Each document has a unique ID and can have multiple fields with one or more values each. The document collection is indexed in a way that documents can be found by searching over the values of all or only some fields. The lookup indexer handles the process of converting a knowledge graph into such a document collection.

## Quick start

Lookup is configured by one file, `config.yml`. It says where the data comes from and which
fields the index has. This is a shortened version of [examples/dbpedia.yml](./examples/dbpedia.yml),
a search over DBpedia labels:

```yaml
dataSources:
  dbpedia:                      # a name of your choice
    mode: sparql
    sparqlEndpoint: https://dbpedia.org/sparql

fields:
  label:                        # a field of the index
    type: text
    search:
      queryByDefault: true      # searched when a query names no field
      highlight: true
    queries:                    # the SPARQL query that fills the field
      - >
        SELECT ?resource ?label WHERE {
          ?resource <http://www.w3.org/2000/01/rdf-schema#label> ?label .
          FILTER(lang(?label) = 'en')
          #VALUES#
        }
        LIMIT 10000
```

Each query returns pairs: the first variable is the document (here a DBpedia resource), the
second a value of the field. `#VALUES#` is where Lookup restricts the query to the resources
of a run.

Start Lookup with the example. Lookup reads its configuration from `data/config.yml`
(in the image `/data/config.yml`), and only under exactly this name, so copy the example there:

```
mkdir -p data && cp examples/dbpedia.yml data/config.yml
docker run -p 8082:8082 -v $(pwd)/data:/data ghcr.io/dbpedia/lookup:latest
# or: java -jar lookup.jar
```

Lookup is already running? Send the example instead; it is saved as `data/config.yml`:

```
curl -X PUT http://localhost:8082/api/config -H 'Content-Type: application/yaml' \
  --data-binary @examples/dbpedia.yml
```

Index two resources, then search:

```
curl -X POST http://localhost:8082/api/index/run \
  --data-urlencode "values=http://dbpedia.org/resource/Berlin,http://dbpedia.org/resource/Leipzig"
curl "http://localhost:8082/api/search?query=Ber"
```

The [examples folder](./examples) has more configurations: Wikidata, local RDF files and
Databus collections.

### Changing the configuration

Edit `config.yml` while Lookup is stopped, or change it over HTTP while it runs: the whole
configuration with `PUT /api/config`, or one data source, field or the search settings at a
time. Every change over HTTP is written back to the file. Open [http://localhost:8082/api](http://localhost:8082/api)
in a browser for the API documentation, where you can also send the requests. The
[server documentation](./doc/server.md) explains all settings.

> The configuration and index endpoints work without authentication: make sure to only expose `/api/search` publicly.

## Documentation

* `GET /api` — the complete API reference (OpenAPI 3.1; HTML in a browser)
* [Server](./doc/server.md): starting, options, fields, settings, searching, 1.x config files
* [Indexing](./doc/indexing.md): field queries, `#VALUES#`, runs, the run report, migrating 1.x index requests

Upgrading from 1.x: an existing `-c config.yml` still works (it is translated and copied to
`data/config.yml`, with a deprecation warning). The Docker image now keeps configuration and
index in `/data`; to keep using a mounted 1.x config, pass `-c /resources/config.yml` as the
command.
Index requests no longer carry a `config`; see [migrating](./doc/indexing.md#migrating-from-lookup-1x).

## Discussion

There is a discussion thread on the DBpedia forums for questions and suggestions concerning this app and service [here](https://forum.dbpedia.org/t/new-dbpedia-lookup-application/607).

## Building

The Docker build compiles the jar itself, so you don't need a local Maven:
```
docker build -t lookup .
```

`docker compose up --build` does the same. To get only the jar, without an image:
```
docker buildx build --target jar --output type=local,dest=dist .   # writes dist/lookup.jar
```

With a local Maven, `mvn package` writes `target/lookup-<version>-jar-with-dependencies.jar`.

## Releases

Each [GitHub release](https://github.com/dbpedia/dbpedia-lookup/releases) has:

* `lookup.jar`, the runnable server jar (`java -jar lookup.jar`), plus its checksum `lookup.jar.sha256`
* the image `ghcr.io/dbpedia/lookup:<version>`, for amd64 and arm64

Download URL of the jar: `https://github.com/dbpedia/dbpedia-lookup/releases/download/<tag>/lookup.jar`

