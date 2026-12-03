package org.dbpedia.lookup.config;

import java.util.Locale;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/**
 * Search settings that belong to no single field. Omitted values take defaults that give useful
 * results on a fresh Lookup ({@link #DEFAULT}); {@link #LEGACY} holds the values Lookup 1.x used
 * when a config left them out. The format is stored in upper case.
 */
@JsonPropertyOrder({ "exactMatchBoost", "prefixMatchBoost", "fuzzyMatchBoost", "fuzzyEditDistance",
        "fuzzyPrefixLength", "maxResults", "maxResultsCap", "minScore", "format", "boostFormula" })
public record SearchSettings(float exactMatchBoost, float prefixMatchBoost, float fuzzyMatchBoost,
        int fuzzyEditDistance, int fuzzyPrefixLength, int maxResults, int maxResultsCap, float minScore,
        String format, String boostFormula) {

    public static final String FORMAT_XML = "XML";

    public static final String FORMAT_JSON = "JSON";

    public static final String FORMAT_JSON_FULL = "JSON_FULL";

    public static final String FORMAT_JSON_RAW = "JSON_RAW";

    public static final SearchSettings DEFAULT = new SearchSettings(10f, 7f, 1f, 2, 2, 100, 0, 0f, FORMAT_JSON, null);

    /** The values Lookup 1.x used for settings a config file left out. */
    public static final SearchSettings LEGACY = new SearchSettings(0f, 0f, 0f, 0, 0, 0, 0, 0f, FORMAT_XML, null);

    public SearchSettings {
        format = format == null ? null : format.toUpperCase(Locale.ROOT);
        boostFormula = boostFormula == null || boostFormula.isBlank() ? null : boostFormula;
    }

    /** Reads a {@code search} block; omitted values take the values of {@link #DEFAULT}. */
    @JsonCreator
    static SearchSettings fromJson(@JsonProperty("exactMatchBoost") Float exactMatchBoost,
            @JsonProperty("prefixMatchBoost") Float prefixMatchBoost,
            @JsonProperty("fuzzyMatchBoost") Float fuzzyMatchBoost,
            @JsonProperty("fuzzyEditDistance") Integer fuzzyEditDistance,
            @JsonProperty("fuzzyPrefixLength") Integer fuzzyPrefixLength,
            @JsonProperty("maxResults") Integer maxResults, @JsonProperty("maxResultsCap") int maxResultsCap,
            @JsonProperty("minScore") float minScore, @JsonProperty("format") String format,
            @JsonProperty("boostFormula") String boostFormula) {
        SearchSettings d = DEFAULT;
        return new SearchSettings(
                exactMatchBoost == null ? d.exactMatchBoost : exactMatchBoost,
                prefixMatchBoost == null ? d.prefixMatchBoost : prefixMatchBoost,
                fuzzyMatchBoost == null ? d.fuzzyMatchBoost : fuzzyMatchBoost,
                fuzzyEditDistance == null ? d.fuzzyEditDistance : fuzzyEditDistance,
                fuzzyPrefixLength == null ? d.fuzzyPrefixLength : fuzzyPrefixLength,
                maxResults == null ? d.maxResults : maxResults,
                maxResultsCap, minScore, format == null ? d.format : format, boostFormula);
    }
}
