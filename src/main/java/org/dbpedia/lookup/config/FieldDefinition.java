package org.dbpedia.lookup.config;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.dbpedia.lookup.Constants;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/**
 * One field of the index: how it is stored ({@code type}), how it is searched by default
 * ({@code search}) and which SPARQL SELECT queries fill it ({@code queries}). Each query returns
 * the document URI as its first and the value as its second projected variable.
 *
 * <p>
 * The name is not serialized: it is the key in {@code fields} and the last segment of
 * {@code /api/config/fields/{name}}.
 */
@JsonPropertyOrder({ "type", "search", "queries" })
public record FieldDefinition(@JsonIgnore String name, String type, SearchDefaults search, List<FieldQuery> queries) {

    public FieldDefinition {
        type = type == null ? Constants.CONFIG_FIELD_TYPE_TEXT : type;
        search = search == null ? SearchDefaults.DEFAULT : search;
        queries = queries == null ? List.of() : Collections.unmodifiableList(new ArrayList<>(queries));
    }

    @JsonCreator
    static FieldDefinition fromJson(@JsonProperty("type") String type, @JsonProperty("search") SearchDefaults search,
            @JsonProperty("queries") List<FieldQuery> queries) {
        return new FieldDefinition(null, type, search, queries);
    }

    public FieldDefinition withName(String name) {
        return new FieldDefinition(name, type, search, queries);
    }
}
