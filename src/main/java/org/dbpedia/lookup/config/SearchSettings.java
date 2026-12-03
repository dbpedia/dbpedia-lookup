package org.dbpedia.lookup.config;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/**
 * Search settings that belong to no single field. The defaults give useful results on a fresh
 * Lookup; {@link #legacyDefaults()} gives the values Lookup 1.x used when a config left them out.
 */
@JsonPropertyOrder({ "exactMatchBoost", "prefixMatchBoost", "fuzzyMatchBoost", "fuzzyEditDistance",
        "fuzzyPrefixLength", "maxResults", "maxResultsCap", "minScore", "format", "boostFormula" })
public class SearchSettings {

    public static final String FORMAT_XML = "XML";

    public static final String FORMAT_JSON = "JSON";

    public static final String FORMAT_JSON_FULL = "JSON_FULL";

    public static final String FORMAT_JSON_RAW = "JSON_RAW";

    private float exactMatchBoost = 10f;

    private float prefixMatchBoost = 7f;

    private float fuzzyMatchBoost = 1f;

    private int fuzzyEditDistance = 2;

    private int fuzzyPrefixLength = 2;

    private int maxResults = 100;

    private int maxResultsCap = 0;

    private float minScore = 0f;

    private String format = FORMAT_JSON;

    private String boostFormula;

    /** The values Lookup 1.x used for settings a config file left out. */
    public static SearchSettings legacyDefaults() {
        SearchSettings settings = new SearchSettings();
        settings.exactMatchBoost = 0f;
        settings.prefixMatchBoost = 0f;
        settings.fuzzyMatchBoost = 0f;
        settings.fuzzyEditDistance = 0;
        settings.fuzzyPrefixLength = 0;
        settings.maxResults = 0;
        settings.maxResultsCap = 0;
        settings.minScore = 0f;
        settings.format = FORMAT_XML;
        settings.boostFormula = null;
        return settings;
    }

    public float getExactMatchBoost() {
        return exactMatchBoost;
    }

    public void setExactMatchBoost(float exactMatchBoost) {
        this.exactMatchBoost = exactMatchBoost;
    }

    public float getPrefixMatchBoost() {
        return prefixMatchBoost;
    }

    public void setPrefixMatchBoost(float prefixMatchBoost) {
        this.prefixMatchBoost = prefixMatchBoost;
    }

    public float getFuzzyMatchBoost() {
        return fuzzyMatchBoost;
    }

    public void setFuzzyMatchBoost(float fuzzyMatchBoost) {
        this.fuzzyMatchBoost = fuzzyMatchBoost;
    }

    public int getFuzzyEditDistance() {
        return fuzzyEditDistance;
    }

    public void setFuzzyEditDistance(int fuzzyEditDistance) {
        this.fuzzyEditDistance = fuzzyEditDistance;
    }

    public int getFuzzyPrefixLength() {
        return fuzzyPrefixLength;
    }

    public void setFuzzyPrefixLength(int fuzzyPrefixLength) {
        this.fuzzyPrefixLength = fuzzyPrefixLength;
    }

    public int getMaxResults() {
        return maxResults;
    }

    public void setMaxResults(int maxResults) {
        this.maxResults = maxResults;
    }

    public int getMaxResultsCap() {
        return maxResultsCap;
    }

    public void setMaxResultsCap(int maxResultsCap) {
        this.maxResultsCap = maxResultsCap;
    }

    public float getMinScore() {
        return minScore;
    }

    public void setMinScore(float minScore) {
        this.minScore = minScore;
    }

    public String getFormat() {
        return format;
    }

    public void setFormat(String format) {
        this.format = format;
    }

    public String getBoostFormula() {
        return boostFormula;
    }

    public void setBoostFormula(String boostFormula) {
        this.boostFormula = boostFormula == null || boostFormula.isBlank() ? null : boostFormula;
    }

    public SearchSettings copy() {
        SearchSettings copy = new SearchSettings();
        copy.exactMatchBoost = exactMatchBoost;
        copy.prefixMatchBoost = prefixMatchBoost;
        copy.fuzzyMatchBoost = fuzzyMatchBoost;
        copy.fuzzyEditDistance = fuzzyEditDistance;
        copy.fuzzyPrefixLength = fuzzyPrefixLength;
        copy.maxResults = maxResults;
        copy.maxResultsCap = maxResultsCap;
        copy.minScore = minScore;
        copy.format = format;
        copy.boostFormula = boostFormula;
        return copy;
    }
}
