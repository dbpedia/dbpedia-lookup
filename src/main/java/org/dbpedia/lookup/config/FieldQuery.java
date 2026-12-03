package org.dbpedia.lookup.config;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/**
 * One SPARQL query of a field and the data source it runs against. {@code source} names an
 * entry of {@code dataSources}; it may be left out while there is at most one data source.
 * A plain string is read as a query without {@code source}.
 */
@JsonPropertyOrder({ "source", "query" })
@JsonInclude(JsonInclude.Include.NON_NULL)
public final class FieldQuery {

    private final String source;

    private final String query;

    @JsonCreator
    public FieldQuery(@JsonProperty("source") String source, @JsonProperty("query") String query) {
        this.source = source;
        this.query = query;
    }

    /** A query without source, e.g. from the plain-string form. */
    @JsonCreator
    public static FieldQuery of(String query) {
        return new FieldQuery(null, query);
    }

    /** The name of the data source, or null for the only one. */
    public String getSource() {
        return source;
    }

    public String getQuery() {
        return query;
    }
}
