package org.dbpedia.lookup.config;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/**
 * One SPARQL query of a field and the data source it runs against. {@code source} names an
 * entry of {@code dataSources}; it may be null while there is at most one data source. A plain
 * string is read as a query without source.
 */
@JsonPropertyOrder({ "source", "query" })
@JsonInclude(JsonInclude.Include.NON_NULL)
public record FieldQuery(String source, String query) {

    /** A query without source, e.g. from the plain-string form. */
    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static FieldQuery of(String query) {
        return new FieldQuery(null, query);
    }
}
