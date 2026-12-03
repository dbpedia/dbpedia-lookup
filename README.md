# DBpedia Lookup - Generic RDF Indexer & Searcher

## About

The DBpedia Lookup can be used to index and search the contents of RDF files or databases. 

The search engine is based on the Lucene framework. RDF parsing and SPARQL querying is utilizing the Apache Jena framework, thus supporting a wide range of RDF formats.

## How does it work?

The general idea behind this indexer is leveraging the power of the SPARQL query language to select specific key-value pairs from a knowledge graph and add them to a inverse index. A user can then search over values and quickly retreive associated keys using fuzzy matching.

In order to create a meaningful index structure, it is important to have a rough understanding of the knowledge graph being indexed and to design the SPARQL queries accordingly.

A Lucene index can be understood as a collection of documents. Each document has a unique ID and can have multiple fields with one or more values each. The document collection is indexed in a way that documents can be found by searching over the values of all or only some fields. The lookup indexer handles the process of converting a knowledge graph into such a document collection.

## Quickstart Example

The [examples folder](https://github.com/dbpedia/dbpedia-lookup/tree/main/examples) contains configuration files for a search index over a part of the **DBpedia knowledge graph** (using [https://dbpedia.org/sparql](https://dbpedia.org/sparql)). 

It contains 

* a configuration file for the lookup server instance ([config.yml](https://github.com/dbpedia/dbpedia-lookup/tree/main/examples/config.yml)) 
* a configuration file for the indexing request ([dbpedia-resource-indexer.yml](https://github.com/dbpedia/dbpedia-lookup/tree/main/examples/indexing/dbpedia-resource-indexer.yml))

### Step 1
Run a server instance using the provided configuration in [config.yml](https://github.com/dbpedia/dbpedia-lookup/tree/main/examples/config.yml).

You can run the *"Launch Lookup Server"* setup from the [launch-config.json](../.vscode/launch.json) in Visual Studio Code.
Alternatively, you can use maven to build a `.jar` file by issuing

```
mvn package
```
and then running the resulting `lookup-1.0-jar-with-dependencies.jar` file via
```
java -jar ./target/lookup-1.0-jar-with-dependencies.jar -c ../examples/config.yml
```

### Step 2

Run the indexing process. Issue the following HTTP request:

```
curl --request POST \
  --url http://localhost:8082/api/index/run \
  --header 'Content-Type: multipart/form-data' \
  --form config=@index-config.yml \
  --form values=http://dbpedia.org/resource/Berlin,http://dbpedia.org/resource/Leipzig,http://dbpedia.org/resource/Hamburg
```

This will send and indexing request to the indexer API that will fetch indexable data for the specified resource URIs from the DBpedia knowledge graph

### Step 3

Subsequently, the following request should return a result with the DBpedia entry of the city Berlin.

```
curl http://localhost:8082/api/search?query=Ber
```

## Configurations

There are two types of configuration files for lookup, each with their own documentation: 

* **Indexing Configuration:** [here](./doc/indexing.md).
* **Server Configuration:** [here](./doc/server.md)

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

* `lookup.jar`, the runnable server jar (`java -jar lookup.jar -c config.yml`), plus its checksum `lookup.jar.sha256`
* the image `ghcr.io/dbpedia/lookup:<version>`, for amd64 and arm64

Download URL of the jar: `https://github.com/dbpedia/dbpedia-lookup/releases/download/<tag>/lookup.jar`

Branches and images:

* `dev` is the working branch. Every push builds `ghcr.io/dbpedia/lookup:dev`.
* `main` holds released code only. Merge `dev` into `main` to prepare a release.

To release:

1. Set the new version in `pom.xml` on `dev` (for example `1.2.0`) and merge `dev` into `main`.
2. Create a GitHub release on `main` with the tag `1.2.0` (or `v1.2.0`). The tag must match the `pom.xml` version, or the workflow stops.
3. The [release workflow](.github/workflows/release.yml) attaches the jar to the release and pushes the images (`:1.2.0` and `:latest`; a pre-release does not move `:latest`).
