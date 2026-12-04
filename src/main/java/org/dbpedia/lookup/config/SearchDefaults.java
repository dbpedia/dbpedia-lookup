package org.dbpedia.lookup.config;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/**
 * The default search behaviour of one field. Every value can still be overridden per request
 * (e.g. {@code labelWeight=2}). Omitted values take their defaults: weight 1, tokenize true,
 * every other flag false, no aliases.
 */
@JsonPropertyOrder({ "weight", "queryByDefault", "required", "exact", "tokenize", "allowPartialMatch", "highlight",
        "aliases" })
public record SearchDefaults(float weight, boolean queryByDefault, boolean required, boolean exact,
        boolean tokenize, boolean allowPartialMatch, boolean highlight, List<String> aliases) {

    public static final SearchDefaults DEFAULT = new SearchDefaults(1f, false, false, false, true, false, false, null);

    public SearchDefaults {
        aliases = aliases == null ? List.of() : Collections.unmodifiableList(new ArrayList<>(aliases));
    }

    /** Reads a {@code search} block; omitted values take their defaults. */
    @JsonCreator
    static SearchDefaults fromJson(@JsonProperty("weight") Float weight,
            @JsonProperty("queryByDefault") boolean queryByDefault, @JsonProperty("required") boolean required,
            @JsonProperty("exact") boolean exact, @JsonProperty("tokenize") Boolean tokenize,
            @JsonProperty("allowPartialMatch") boolean allowPartialMatch, @JsonProperty("highlight") boolean highlight,
            @JsonProperty("aliases") List<String> aliases) {
        return new SearchDefaults(weight == null ? 1f : weight, queryByDefault, required, exact,
                tokenize == null || tokenize, allowPartialMatch, highlight, aliases);
    }
}
