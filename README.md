# DBpedia Lookup - Generic RDF Indexer & Searcher

## About

The DBpedia Lookup can be used to index and search the contents of RDF files or databases. 

The search engine is based on the Lucene framework. RDF parsing and SPARQL querying is utilizing the Apache Jena framework, thus supporting a wide range of RDF formats.

## How does it work?

The general idea behind this indexer is leveraging the power of the SPARQL query language to select specific key-value pairs from a knowledge graph and add them to a inverse index. A user can then search over values and quickly retreive associated keys using fuzzy matching.

In order to create a meaningful index structure, it is important to have a rough understanding of the knowledge graph being indexed and to design the SPARQL queries accordingly.

A Lucene index can be understood as a collection of documents. Each document has a unique ID and can have multiple fields with one or more values each. The document collection is indexed in a way that documents can be found by searching over the values of all or only some fields. The lookup indexer handles the process of converting a knowledge graph into such a document collection.

## Quick start

Start Lookup (no config needed; its configuration file and index live in `./data`):

```
docker run -p 8082:8082 -v $(pwd)/data:/data ghcr.io/dbpedia/lookup:latest
# or: java -jar lookup.jar
```

Open [http://localhost:8082/api](http://localhost:8082/api) in a browser for the interactive API
documentation, or fetch it as OpenAPI (`curl http://localhost:8082/api`). Then configure and fill
the index over HTTP:

```
# 1. Where index runs read data from, under a name of your choice
curl -X PUT http://localhost:8082/api/config/dataSources/dbpedia -H 'Content-Type: application/json' \
  -d '{"mode":"sparql","sparqlEndpoint":"https://dbpedia.org/sparql"}'

# 2. A field: how it is searched and which SPARQL query fills it, from which data source
curl -X PUT http://localhost:8082/api/config/fields/label -H 'Content-Type: application/json' -d '{
  "search": {"queryByDefault": true, "highlight": true},
  "queries": [{"source": "dbpedia", "query": "SELECT ?resource ?label WHERE { ?resource <http://www.w3.org/2000/01/rdf-schema#label> ?label . FILTER(lang(?label) = \"en\") #VALUES# } LIMIT 1000"}]
}'

# The LIMIT keeps a rebuild bounded: without it, a rebuild would index every English label in DBpedia

# 3. Index some resources
curl -X POST http://localhost:8082/api/index/run   --data-urlencode "values=http://dbpedia.org/resource/Berlin,http://dbpedia.org/resource/Leipzig"

# 4. Search
curl "http://localhost:8082/api/search?query=Ber"
```

Every change is written to `data/config.yml`, which Lookup reads at the next start. Instead of
steps 1 and 2 you can start with a configuration file: copy an example before starting, for
example `cp examples/dbpedia.yml data/config.yml`. The [examples folder](./examples) has
configurations for DBpedia, Wikidata, local RDF files and Databus collections.

The configuration endpoints are not authenticated: expose only `/api/search` publicly.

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

Branches and images:

* `dev` is the working branch. Every push builds `ghcr.io/dbpedia/lookup:dev`.
* `main` holds released code only. Merge `dev` into `main` to prepare a release.

To release:

1. Set the new version in `pom.xml` on `dev` (for example `1.2.0`) and merge `dev` into `main`.
2. Create a GitHub release on `main` with the tag `1.2.0` (or `v1.2.0`). The tag must match the `pom.xml` version, or the workflow stops.
3. The [release workflow](.github/workflows/release.yml) attaches the jar to the release and pushes the images (`:1.2.0` and `:latest`; a pre-release does not move `:latest`).
