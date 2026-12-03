package org.dbpedia.lookup.config;

import java.util.ArrayList;
import java.util.List;

import org.dbpedia.lookup.Constants;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/**
 * One field of the index: how it is stored ({@code type}), how it is searched by default
 * ({@code search}) and which SPARQL SELECT queries fill it ({@code queries}). Each query returns
 * the document URI as its first and the value as its second projected variable.
 *
 * <p>
 * The name is not part of the serialized field: it is the key in {@code fields} and the last
 * segment of {@code /api/config/fields/{name}}.
 */
@JsonPropertyOrder({ "type", "search", "queries" })
public class FieldDefinition {

    @JsonIgnore
    private String name;

    private String type = Constants.CONFIG_FIELD_TYPE_TEXT;

    private SearchDefaults search = new SearchDefaults();

    private List<FieldQuery> queries = new ArrayList<>();

    @JsonIgnore
    public String getName() {
        return name;
    }

    @JsonIgnore
    public void setName(String name) {
        this.name = name;
    }

    public String getType() {
        return type;
    }

    public void setType(String type) {
        this.type = type;
    }

    public SearchDefaults getSearch() {
        return search;
    }

    public void setSearch(SearchDefaults search) {
        this.search = search == null ? new SearchDefaults() : search;
    }

    public List<FieldQuery> getQueries() {
        return queries;
    }

    public void setQueries(List<FieldQuery> queries) {
        this.queries = queries == null ? new ArrayList<>() : new ArrayList<>(queries);
    }

    public FieldDefinition copy() {
        FieldDefinition copy = new FieldDefinition();
        copy.name = name;
        copy.type = type;
        copy.search = search.copy();
        copy.queries = new ArrayList<>(queries);
        return copy;
    }
}
