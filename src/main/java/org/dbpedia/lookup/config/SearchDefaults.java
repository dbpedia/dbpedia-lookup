package org.dbpedia.lookup.config;

import java.util.ArrayList;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/**
 * The default search behaviour of one field. Every value can still be overridden per request
 * (e.g. {@code labelWeight=2}).
 */
@JsonPropertyOrder({ "weight", "queryByDefault", "required", "exact", "tokenize", "allowPartialMatch", "highlight",
        "aliases" })
public class SearchDefaults {

    private float weight = 1f;

    private boolean queryByDefault;

    private boolean required;

    private boolean exact;

    private boolean tokenize = true;

    private boolean allowPartialMatch;

    private boolean highlight;

    private List<String> aliases = new ArrayList<>();

    public float getWeight() {
        return weight;
    }

    public void setWeight(float weight) {
        this.weight = weight;
    }

    public boolean isQueryByDefault() {
        return queryByDefault;
    }

    public void setQueryByDefault(boolean queryByDefault) {
        this.queryByDefault = queryByDefault;
    }

    public boolean isRequired() {
        return required;
    }

    public void setRequired(boolean required) {
        this.required = required;
    }

    public boolean isExact() {
        return exact;
    }

    public void setExact(boolean exact) {
        this.exact = exact;
    }

    public boolean isTokenize() {
        return tokenize;
    }

    public void setTokenize(boolean tokenize) {
        this.tokenize = tokenize;
    }

    public boolean isAllowPartialMatch() {
        return allowPartialMatch;
    }

    public void setAllowPartialMatch(boolean allowPartialMatch) {
        this.allowPartialMatch = allowPartialMatch;
    }

    public boolean isHighlight() {
        return highlight;
    }

    public void setHighlight(boolean highlight) {
        this.highlight = highlight;
    }

    public List<String> getAliases() {
        return aliases;
    }

    public void setAliases(List<String> aliases) {
        this.aliases = aliases == null ? new ArrayList<>() : new ArrayList<>(aliases);
    }

    public SearchDefaults copy() {
        SearchDefaults copy = new SearchDefaults();
        copy.weight = weight;
        copy.queryByDefault = queryByDefault;
        copy.required = required;
        copy.exact = exact;
        copy.tokenize = tokenize;
        copy.allowPartialMatch = allowPartialMatch;
        copy.highlight = highlight;
        copy.aliases = new ArrayList<>(aliases);
        return copy;
    }
}
