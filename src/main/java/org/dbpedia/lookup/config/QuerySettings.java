package org.dbpedia.lookup.config;

import org.dbpedia.lookup.RequestUtils;

import jakarta.servlet.http.HttpServletRequest;

/**
 * The search settings of one request: the configured {@link SearchSettings}, overridden by the
 * request's parameters.
 */
public class QuerySettings {

	public static final String EXACT_MATCH_BOOST = "exactMatchBoost";

	public static final String PREFIX_MATCH_BOOST = "prefixMatchBoost";

	public static final String MAX_RESULTS = "maxResults";

	public static final String FORMAT = "format";

	public static final String MIN_SCORE = "minScore";

	public static final String FUZZY_MATCH_BOOST = "fuzzyMatchBoost";

	public static final String FUZZY_PREFIX_LENGTH = "fuzzyPrefixLength";

	public static final String FUZZY_EDIT_DISTANCE = "fuzzyEditDistance";

	private float exactMatchBoost;

	private float prefixMatchBoost;

	private int maxResults;

	private int maxResultsCap;

	private String format;

	private float minScore;

	private float fuzzyMatchBoost;

	private int fuzzyPrefixLength;

	private int fuzzyEditDistance;

	private final String boostFormula;

	public QuerySettings(SearchSettings settings) {
		exactMatchBoost = settings.getExactMatchBoost();
		prefixMatchBoost = settings.getPrefixMatchBoost();
		maxResults = settings.getMaxResults();
		maxResultsCap = settings.getMaxResultsCap();
		format = settings.getFormat();
		minScore = settings.getMinScore();
		fuzzyEditDistance = settings.getFuzzyEditDistance();
		fuzzyMatchBoost = settings.getFuzzyMatchBoost();
		fuzzyPrefixLength = settings.getFuzzyPrefixLength();
		boostFormula = settings.getBoostFormula();

		if (format == null || format.equals("")) {
			format = SearchSettings.FORMAT_JSON;
		}
		applyCap();
	}

	private void applyCap() {
		if (maxResultsCap > 0) {
			maxResults = Math.min(maxResults, maxResultsCap);
		}
	}

	public int getFuzzyEditDistance() {
		return fuzzyEditDistance;
	}

	public int getFuzzyPrefixLength() {
		return fuzzyPrefixLength;
	}

	public float getFuzzyMatchBoost() {
		return fuzzyMatchBoost;
	}

	public float getMinScore() {
		return minScore;
	}

	public float getExactMatchBoost() {
		return exactMatchBoost;
	}

	public float getPrefixMatchBoost() {
		return prefixMatchBoost;
	}

	public int getMaxResult() {
		return maxResults;
	}

	public String getFormat() {
		return format;
	}

	public String getBoostFormula() {
		return boostFormula;
	}

	public void parse(HttpServletRequest req) {

		exactMatchBoost = RequestUtils.getFloatParameter(req, EXACT_MATCH_BOOST, exactMatchBoost);
		prefixMatchBoost = RequestUtils.getFloatParameter(req, PREFIX_MATCH_BOOST, prefixMatchBoost);
		maxResults = RequestUtils.getIntParameter(req, MAX_RESULTS, maxResults);
		applyCap();

		format = RequestUtils.getStringParameter(req, FORMAT, format);
		minScore = RequestUtils.getFloatParameter(req, MIN_SCORE, minScore);
		fuzzyMatchBoost = RequestUtils.getFloatParameter(req, FUZZY_MATCH_BOOST, fuzzyMatchBoost);
		fuzzyEditDistance = RequestUtils.getIntParameter(req, FUZZY_EDIT_DISTANCE, fuzzyEditDistance);
		fuzzyPrefixLength = RequestUtils.getIntParameter(req, FUZZY_PREFIX_LENGTH, fuzzyPrefixLength);
	}
}
