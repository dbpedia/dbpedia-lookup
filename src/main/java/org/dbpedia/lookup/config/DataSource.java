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
public record DataSource(String mode, String sparqlEndpoint, String tdbPath, String dataPath, String collectionUri) {

    public static final String MODE_SPARQL = "sparql";

    public static final String MODE_TDB = "tdb";

    public static final String MODE_TDB_BUILD = "tdb_build";

    public static final String MODE_MEMORY = "memory";

    public static DataSource sparql(String endpoint) {
        return new DataSource(MODE_SPARQL, endpoint, null, null, null);
    }

    public static DataSource memory(String dataPath) {
        return new DataSource(MODE_MEMORY, null, null, dataPath, null);
    }
}
