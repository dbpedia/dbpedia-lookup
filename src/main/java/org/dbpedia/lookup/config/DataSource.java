package org.dbpedia.lookup.config;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/**
 * Where index runs read their data from. One of four modes:
 * <ul>
 * <li>{@code sparql}: send the field queries to {@code sparqlEndpoint}</li>
 * <li>{@code tdb}: query an existing TDB2 database at {@code tdbPath}</li>
 * <li>{@code tdb_build}: load {@code dataPath} or {@code collectionUri} into a TDB2 database at
 * {@code tdbPath}, then query it</li>
 * <li>{@code memory}: load {@code dataPath} or {@code collectionUri} into memory, then query it</li>
 * </ul>
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonPropertyOrder({ "mode", "sparqlEndpoint", "tdbPath", "dataPath", "collectionUri" })
public class DataSource {

    public static final String MODE_SPARQL = "sparql";

    public static final String MODE_TDB = "tdb";

    public static final String MODE_TDB_BUILD = "tdb_build";

    public static final String MODE_MEMORY = "memory";

    private String mode;

    private String sparqlEndpoint;

    private String tdbPath;

    private String dataPath;

    private String collectionUri;

    public String getMode() {
        return mode;
    }

    public void setMode(String mode) {
        this.mode = mode;
    }

    public String getSparqlEndpoint() {
        return sparqlEndpoint;
    }

    public void setSparqlEndpoint(String sparqlEndpoint) {
        this.sparqlEndpoint = sparqlEndpoint;
    }

    public String getTdbPath() {
        return tdbPath;
    }

    public void setTdbPath(String tdbPath) {
        this.tdbPath = tdbPath;
    }

    public String getDataPath() {
        return dataPath;
    }

    public void setDataPath(String dataPath) {
        this.dataPath = dataPath;
    }

    public String getCollectionUri() {
        return collectionUri;
    }

    public void setCollectionUri(String collectionUri) {
        this.collectionUri = collectionUri;
    }

    public DataSource copy() {
        DataSource copy = new DataSource();
        copy.mode = mode;
        copy.sparqlEndpoint = sparqlEndpoint;
        copy.tdbPath = tdbPath;
        copy.dataPath = dataPath;
        copy.collectionUri = collectionUri;
        return copy;
    }
}
