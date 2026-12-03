package org.dbpedia.lookup.searcher;

import java.io.File;
import java.io.IOException;
import java.text.ParseException;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.analysis.TokenStream;
import org.apache.lucene.analysis.standard.StandardAnalyzer;
import org.apache.lucene.analysis.tokenattributes.CharTermAttribute;
import org.apache.lucene.document.Document;
import org.apache.lucene.document.LatLonPoint;
import org.apache.lucene.document.LongPoint;
import org.apache.lucene.document.StoredField;
import org.apache.lucene.expressions.Expression;
import org.apache.lucene.expressions.SimpleBindings;
import org.apache.lucene.expressions.js.JavascriptCompiler;
import org.apache.lucene.index.DirectoryReader;
import org.apache.lucene.index.DocValuesType;
import org.apache.lucene.index.FieldInfo;
import org.apache.lucene.index.IndexableField;
import org.apache.lucene.index.LeafReader;
import org.apache.lucene.index.LeafReaderContext;
import org.apache.lucene.index.PointValues;
import org.apache.lucene.index.StoredFields;
import org.apache.lucene.index.Term;
import org.apache.lucene.queries.function.FunctionScoreQuery;
import org.apache.lucene.search.BooleanClause.Occur;
import org.apache.lucene.search.BooleanQuery;
import org.apache.lucene.search.BoostQuery;
import org.apache.lucene.search.DoubleValuesSource;
import org.apache.lucene.search.FuzzyQuery;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.search.PrefixQuery;
import org.apache.lucene.search.Query;
import org.apache.lucene.search.ScoreDoc;
import org.apache.lucene.search.TermQuery;
import org.apache.lucene.search.TopDocs;
import org.apache.lucene.search.highlight.Fragmenter;
import org.apache.lucene.search.highlight.Highlighter;
import org.apache.lucene.search.highlight.InvalidTokenOffsetsException;
import org.apache.lucene.search.highlight.QueryScorer;
import org.apache.lucene.search.highlight.SimpleHTMLFormatter;
import org.apache.lucene.search.highlight.SimpleSpanFragmenter;
import org.apache.lucene.search.join.JoinUtil;
import org.apache.lucene.search.join.ScoreMode;
import org.apache.lucene.store.FSDirectory;
import org.dbpedia.lookup.Constants;
import org.dbpedia.lookup.TimeUtils;
import org.dbpedia.lookup.config.LookupConfig;
import org.dbpedia.lookup.config.LookupField;
import org.dbpedia.lookup.config.QuerySettings;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Constructs queries and runs searches on the lucene index
 *
 * @author Jan Forberg
 *
 */
public final class LookupSearcher {

    private static final String FIELD_DOCUMENTS = "docs";

    private static final String FIELD_RESULT = "result";

    private static final String FIELD_DOCUMENT_ID = "id";

    private static final String FIELD_COUNT = "count";

    private static final String FIELD_VALUE = "value";

    private static final String FIELD_HIGHLIGHT = "highlight";

    private IndexSearcher searcher;

    private DoubleValuesSource boostValueSource;

    private final SimpleHTMLFormatter formatter;

    private DirectoryReader reader;

    private final StandardAnalyzer analyzer;

    private final LookupConfig config;

    private FSDirectory directory;

    public LookupSearcher(LookupConfig config) throws IOException, java.text.ParseException {

        if (config == null) {
            this.config = LookupConfig.getDefault();
        } else {
            this.config = config;
        }

        this.formatter = new SimpleHTMLFormatter();
        this.analyzer = new StandardAnalyzer();

        refresh();

        if (this.config.getBoostFormula() != null) {
            createBoostSource(this.config);
        }
    }

    public void refresh() {
        closeReaders();

        try {
            this.directory = FSDirectory.open(new File(config.getIndexPath()).toPath());
            this.reader = DirectoryReader.open(directory);
            this.searcher = new IndexSearcher(reader);

            // Populate config from index fields
            populateFieldsFromIndex();

            System.out.println("Searcher has been refreshed");
        } catch (IOException e) {
            System.out.println("Searcher could not find an index to read at " + config.getIndexPath() + ".");
        }
    }

    private void closeReaders() {
        if (directory != null) {
            try {
                directory.close();
            } catch (IOException e) {
            }
        }
        if (reader != null) {
            try {
                reader.close();
            } catch (IOException e) {
            }
        }
    }

    private void populateFieldsFromIndex() throws IOException {
        Map<String, LookupField> existing = new HashMap<>();

        if (config.getLookupFields() != null) {
            for (LookupField lf : config.getLookupFields()) {
                existing.put(lf.getName(), lf);
            }
        }

        for (LeafReaderContext leaf : reader.leaves()) {
            for (FieldInfo fi : leaf.reader().getFieldInfos()) {
                if (!existing.containsKey(fi.name)) {
                    LookupField lf = createLookupField(fi, leaf.reader());
                    existing.put(fi.name, lf);
                }
            }
        }

        config.setLookupFields(existing.values().toArray(new LookupField[0]));
    }

    private LookupField createLookupField(FieldInfo fi, LeafReader reader) throws IOException {
        LookupField lf = new LookupField();
        lf.setName(fi.name);
        lf.setQueryByDefault(true); // sensible default for ad-hoc config
        lf.setWeight(1.0f);

        DocValuesType dvType = fi.getDocValuesType();
        String lowerName = fi.name.toLowerCase();

        switch (dvType) {
            case NUMERIC:
                if (lowerName.contains("lat") || lowerName.contains("lon")) {
                    lf.setType(Constants.CONFIG_FIELD_TYPE_GEO);
                    lf.setTokenize(false);
                } else if (lowerName.contains("date") || lowerName.contains("time")) {
                    lf.setType(Constants.CONFIG_FIELD_TYPE_TIME);
                    lf.setTokenize(false);
                } else {
                    lf.setType(Constants.CONFIG_FIELD_TYPE_NUMERIC);
                    lf.setTokenize(false);
                }
                break;

            case SORTED_SET:
                lf.setType(Constants.CONFIG_FIELD_TYPE_STORED_SORTED);
                lf.setTokenize(false);
                break;

            case SORTED:
                lf.setType(Constants.CONFIG_FIELD_TYPE_STRING);
                lf.setTokenize(true);
                lf.setAllowPartialMatch(true);
                break;

            case BINARY:
                lf.setType(Constants.CONFIG_FIELD_TYPE_STORED);
                lf.setTokenize(false);
                break;

            case NONE:
            default:
                // GEO detection by point values
                PointValues points = reader.getPointValues(fi.name);
                if (points != null && points.getNumDimensions() == 2 && points.getBytesPerDimension() == Double.BYTES) {
                    lf.setType(Constants.CONFIG_FIELD_TYPE_GEO);
                    lf.setTokenize(false);
                } else if (lowerName.contains("uri") || lowerName.contains("url")) {
                    lf.setType(Constants.CONFIG_FIELD_TYPE_URI);
                    lf.setTokenize(false);
                } else {
                    lf.setType(Constants.CONFIG_FIELD_TYPE_TEXT);
                    lf.setTokenize(true);
                }
                break;
        }

        return lf;
    }

    /*
    public void refresh() {

        if (directory != null) {
            try {
                directory.close();
            } catch (IOException e) {
                e.printStackTrace();
            }
        }

        if (reader != null) {
            try {
                reader.close();
            } catch (IOException e) {
                e.printStackTrace();
            }
        }

        try {
            this.directory = FSDirectory.open(new File(config.getIndexPath()).toPath());
            this.reader = DirectoryReader.open(directory);
            this.searcher = new IndexSearcher(reader);
            System.out.println("Searcher has been refreshed");
        } catch (IOException e) {
            System.out.println("Searcher could not find an index to read at " + config.getIndexPath() + ".");
        }
    } */
    private void createBoostSource(LookupConfig config) {

        String boostFormula = config.getBoostFormula();

        if (boostFormula == null) {
            return;
        }

        try {
            Expression expression = JavascriptCompiler.compile(boostFormula);
            SimpleBindings bindings = new SimpleBindings();

            for (String variable : expression.variables) {
                System.out.println("Adding double value source for " + variable);
                bindings.add(variable, DoubleValuesSource.fromLongField(variable));
            }

            this.boostValueSource = expression.getDoubleValuesSource(bindings);

        } catch (final ParseException e) {
            System.err.println("Failed to create boost value source:");
            System.err.println(e.getMessage());
            this.boostValueSource = null;
        }
    }

    /**
     * Searches the index based on a given query
     *
     * @param queryMap Maps a queryfield for a field specific query
     * @param maxHits max number of search results
     * @return
     */
    public JSONObject search(QuerySettings settings, HashMap<LookupField, String> queryMap,
            String join) {

        LookupField[] fields = new LookupField[queryMap.size()];
        String[] queries = new String[queryMap.size()];

        int i = 0;

        for (Entry<LookupField, String> entry : queryMap.entrySet()) {
            fields[i] = entry.getKey();
            queries[i] = entry.getValue();
            i++;
        }

        return search(fields, queries, settings, join);
    }

    /**
     * Searches the index based on a given query
     *
     * @param maxHits The maximum amount of search results
     * @return The search results as a string
     */
    public JSONObject search(LookupField[] fields, String[] queries, QuerySettings settings,
            String join) {

        // No index yet (fresh start, nothing indexed): nothing can match
        if (this.searcher == null) {
            return createResults(settings, new JSONArray());
        }

        try {
            if (fields.length != queries.length) {
                return null;
            }

            BooleanQuery.Builder queryBuilder;
            try (StandardAnalyzer standardAnalyzer = new StandardAnalyzer()) {
                queryBuilder = new BooleanQuery.Builder();
                for (int i = 0; i < fields.length; i++) {

                    String field = fields[i].getName();
                    String query = queries[i];
                    boolean required = fields[i].isRequired();
                    boolean allowPartialMatch = fields[i].isAllowPartialMatch();
                    boolean isExact = fields[i].isExact();

                    // System.out.println("Searching on " + field + "(" + fields[i].getType() + ")");
                    if (Constants.CONFIG_FIELD_TYPE_TIME.equals(fields[i].getType())) {
                        if (query.contains(",")) {

                            String[] conditionStrings = query.split(",", -1);
                            if (conditionStrings.length != 2) {
                                continue;
                            }

                            long lowerBound = parseISO8601AsLong(field, conditionStrings[0], Long.MIN_VALUE);
                            long upperBound = parseISO8601AsLong(field, conditionStrings[1], Long.MAX_VALUE);
                            Query rangeQuery = LongPoint.newRangeQuery(field, lowerBound, upperBound);
                            queryBuilder.add(rangeQuery, required ? Occur.MUST : Occur.SHOULD);

                            System.out.println(rangeQuery);
                        } else {
                            long exactValue = parseISO8601AsLong(field, query, Long.MIN_VALUE);
                            Query exactQuery = LongPoint.newExactQuery(field, exactValue);
                            queryBuilder.add(exactQuery, required ? Occur.MUST : Occur.SHOULD);
                        }

                        continue;
                    }

                    if (Constants.CONFIG_FIELD_TYPE_GEO.equals(fields[i].getType())) {
                        Pattern geoBoxPattern = Pattern.compile("\\[(.+?),(.+?) TO (.+?),(.+?)]");
                        Matcher matcher = geoBoxPattern.matcher(query);
                        if (matcher.matches()) {
                            try {
                                double lat1 = Double.parseDouble(matcher.group(1).trim());
                                double lon1 = Double.parseDouble(matcher.group(2).trim());
                                double lat2 = Double.parseDouble(matcher.group(3).trim());
                                double lon2 = Double.parseDouble(matcher.group(4).trim());

                                double minLat = Math.min(lat1, lat2);
                                double maxLat = Math.max(lat1, lat2);
                                double minLon = Math.min(lon1, lon2);
                                double maxLon = Math.max(lon1, lon2);

                                Query geoQuery = LatLonPoint.newBoxQuery(field, minLat, maxLat, minLon, maxLon);
                                queryBuilder.add(geoQuery, required ? Occur.MUST : Occur.SHOULD);
                            } catch (NumberFormatException e) {
                                throw new IllegalArgumentException("Invalid geo bounding box for " + field + ": " + query);
                                // logger.warn("Invalid geo bounding box: " + query, e);
                            }
                        } else {
                            throw new IllegalArgumentException("Invalid geo bounding box for " + field + ": " + query);
                        }

                        continue;
                    }

                    if (Constants.CONFIG_FIELD_TYPE_NUMERIC.equals(fields[i].getType())) {
                        if (query.contains(",")) {
                            // System.out.println("Might be a range query");
                            String[] conditionStrings = query.split(",");

                            if (conditionStrings.length != 2) {
                                continue;
                            }

                            long lowerBound = parseLongWithFallback(conditionStrings[0], Long.MIN_VALUE);
                            long upperBound = parseLongWithFallback(conditionStrings[1], Long.MAX_VALUE);

                            Query rangeQuery = LongPoint.newRangeQuery(field, lowerBound, upperBound);
                            queryBuilder.add(rangeQuery, Occur.MUST);
                        } else {
                            long exactValue = parseLongWithFallback(query, Long.MIN_VALUE);
                            Query exactQuery = LongPoint.newExactQuery(field, exactValue);
                            queryBuilder.add(exactQuery, Occur.MUST);
                        }

                        continue;
                    }

                    List<String> tokens;

                    if (fields[i].tokenize()) {

                        if (isExact) {

                            tokens = new ArrayList<>();
                            String[] exactTokens = query.split(" ");
                            tokens.addAll(Arrays.asList(exactTokens));

                        } else {
                            tokens = analyze(query, standardAnalyzer);
                        }

                    } else {
                        tokens = new ArrayList<>();

                        if (isExact) {
                            tokens.add(query);
                        } else {
                            tokens.add(query.toLowerCase());
                        }
                    }

                    BooleanQuery.Builder tokenQueryBuilder = new BooleanQuery.Builder();

                    for (String token : tokens) {

                        Query boostQuery = new BoostQuery(createQueryFromToken(field, fields[i].isExact(),
                                token, settings), fields[i].getWeight());

                        tokenQueryBuilder = tokenQueryBuilder.add(boostQuery,
                                allowPartialMatch ? Occur.SHOULD : Occur.MUST);
                    }

                    queryBuilder = queryBuilder.add(tokenQueryBuilder.build(), required ? Occur.MUST : Occur.SHOULD);
                }
            }

            Query query = queryBuilder.build();

            if (boostValueSource != null) {
                query = FunctionScoreQuery.boostByValue(query, boostValueSource);
            }

            TopDocs joinDocs = null;

            if (join != null) {

                joinDocs = this.searcher.search(query, 10000);

                query = JoinUtil.createJoinQuery(FIELD_DOCUMENT_ID, true, join,
                        query, this.searcher, ScoreMode.None);

                System.out.println(query);
            }

            return getReturnResults(fields, settings, query, join, joinDocs);

        } catch (IOException e) {
            System.out.println("querying went wrong");
        }

        return null;
    }

    private JSONObject getReturnResults(LookupField[] fields, QuerySettings settings, Query query, String join, TopDocs joinDocs) throws IOException {
        ArrayList<ScoredDocument> documents = runQuery(query, settings.getMaxResult());
        JSONArray documentArray = new JSONArray();
        HashMap<String, Float> joinScoreMap = null;

        if (join != null) {
            StoredFields storedFields = searcher.storedFields();
            ScoreDoc[] hits = joinDocs.scoreDocs;
            joinScoreMap = new HashMap<>();

            for (ScoreDoc hit : hits) {
                int docId = hit.doc;
                Document document = storedFields.document(docId);
                IndexableField field = document.getField(FIELD_DOCUMENT_ID);
                if (field == null) {
                    continue;
                }
                // System.out.println("Adding to score map: " + field.stringValue() + ", score: " + hits[i].score);
                joinScoreMap.put(field.stringValue(), hit.score);
            }
        }

        for (ScoredDocument document : documents) {

            if (join != null) {

                float score = 0;
                IndexableField[] joinFields = document.getDocument().getFields(join);

                for (IndexableField joinField : joinFields) {
                    String value = joinField.stringValue();

                    if (joinScoreMap != null && joinScoreMap.containsKey(value)) {
                        score += joinScoreMap.get(value);
                    }
                }

                // System.out.println("Set joined score to " + score);
                document.setScore(score);
            }
        }

        documents.sort(new ScoreDocumentComparator());

        for (ScoredDocument document : documents) {

            if (document.getScore() < settings.getMinScore()) {
                continue;
            }

            ArrayList<Object> scoreList = new ArrayList<>();
            scoreList.add("" + document.getScore());

            HashMap<String, ArrayList<Object>> documentMap = parseResult(query, fields,
                    document.getDocument(), settings.getFormat());

            documentMap.put("score", scoreList);
            documentArray.put(documentMap);
        }

        return createResults(settings, documentArray);
    }

    private static JSONObject createResults(QuerySettings settings, JSONArray documentArray) {
        JSONObject returnResults = new JSONObject();
        returnResults.put(settings.getFormat().equalsIgnoreCase(LookupConfig.CONFIG_FIELD_FORMAT_XML) ? FIELD_RESULT
                : FIELD_DOCUMENTS, documentArray);

        return returnResults;
    }

    /**
     * Creates a query for a search term token. The query is composed of a
     * prefix query, a fuzzy query with the maximum supported edit distance of 2
     * and an exact match query. Exact matches are weighted much higher then
     * prefix or fuzzy matches. The weights can be adjusted via the config file
     *
     * @param field
     * @param token
     * @return
     * @throws IOException
     */
    private Query createQueryFromToken(String field, boolean isExact, String token, QuerySettings settings)
            throws IOException {

        if (isExact) {
            return new BoostQuery(new TermQuery(new Term(field, token)), settings.getExactMatchBoost());
        }

        Term term = new Term(field, token);

        Query prefixQuery = new BoostQuery(new PrefixQuery(term), settings.getPrefixMatchBoost());
        Query fuzzyQuery = new BoostQuery(
                new FuzzyQuery(term, settings.getFuzzyEditDistance(), settings.getFuzzyPrefixLength()),
                settings.getFuzzyMatchBoost());
        Query termQuery = new BoostQuery(new TermQuery(term), settings.getExactMatchBoost());

        BooleanQuery.Builder builder = new BooleanQuery.Builder();
        builder.setMinimumNumberShouldMatch(1);

        if (settings.getPrefixMatchBoost() > 0) {
            builder.add(prefixQuery, Occur.SHOULD);
        }

        if (settings.getFuzzyMatchBoost() > 0) {
            builder.add(fuzzyQuery, Occur.SHOULD);
        }

        if (settings.getExactMatchBoost() > 0) {
            builder.add(termQuery, Occur.SHOULD);
        }

        return builder.build();
    }

    private List<String> analyze(String text, Analyzer analyzer) throws IOException {
        List<String> result = new ArrayList<>();
        try (TokenStream tokenStream = analyzer.tokenStream(null, text)) {
            CharTermAttribute attr = tokenStream.addAttribute(CharTermAttribute.class);
            tokenStream.reset();
            while (tokenStream.incrementToken()) {
                result.add(attr.toString());
            }
        }
        return result;
    }

    /**
     * Runs a query and returns the results as a list of documents
     *
     * @param query
     * @param maxResults
     * @return
     * @throws IOException
     * @throws InvalidTokenOffsetsException
     */
    private ArrayList<ScoredDocument> runQuery(Query query, int maxResults) throws IOException {

        ArrayList<ScoredDocument> resultList = new ArrayList<>();

        if (maxResults == 0) {

            int hitCount = searcher.count(query);

            ScoredDocument scoredDocument = new ScoredDocument();

            Document document = new Document();
            document.add(new StoredField(FIELD_COUNT, "" + hitCount));

            scoredDocument.setDocument(document);
            scoredDocument.setScore(1);

            resultList.add(scoredDocument);
            return resultList;
        }

        TopDocs docs = searcher.search(query, maxResults);
        StoredFields storedFields = searcher.storedFields();
        ScoreDoc[] hits = docs.scoreDocs;

        for (ScoreDoc hit : hits) {
            int docId = hit.doc;
            // System.out.println(searcher.explain(query, docId));
            Document document = storedFields.document(docId);
            ScoredDocument scoredDocument = new ScoredDocument();
            scoredDocument.setDocument(document);
            scoredDocument.setScore(hit.score);
            resultList.add(scoredDocument);
        }

        return resultList;
    }

    /**
     * Creates a string-value map from a document and tries to highlight the
     * query using the query and search fields used to retrieve the document
     *
     * @param document The document
     * @return The string-value map
     * @throws IOException
     */
    private HashMap<String, ArrayList<Object>> parseResult(Query query, LookupField[] fields, Document document,
            String fieldFormat) {

        HashMap<String, ArrayList<Object>> documentMap = new HashMap<>();

        for (IndexableField f : document.getFields()) {

            if (!documentMap.containsKey(f.name())) {
                documentMap.put(f.name(), new ArrayList<>());
            }

            String value = f.stringValue();
            String name = f.name();

            JSONObject jsonValue = new JSONObject();
            jsonValue.put(FIELD_VALUE, value);

            // Highlight the document field, if the field is one of the search fields
            for (LookupField field : fields) {

                if (name.equals(field.getName()) && field.isHighlight()) {

                    String highlightValue = highlightField(query, name, value);

                    if (highlightValue != null && fieldFormat.equalsIgnoreCase(LookupConfig.CONFIG_FIELD_FORMAT_JSON)) {
                        value = highlightValue;
                    }

                    if (fieldFormat.equalsIgnoreCase(LookupConfig.CONFIG_FIELD_FORMAT_JSON_FULL)) {
                        jsonValue.put(FIELD_HIGHLIGHT, highlightValue != null ? highlightValue : value);
                    }

                    break;
                }
            }

            if (fieldFormat.equalsIgnoreCase(LookupConfig.CONFIG_FIELD_FORMAT_JSON_FULL)) {
                documentMap.get(f.name()).add(jsonValue);
            } else {
                documentMap.get(f.name()).add(value);
            }
        }

        return documentMap;
    }

    private String highlightField(Query query, String name, String value) {

        QueryScorer scorer = new QueryScorer(query, name);

        // used to markup highlighted terms found in the best sections of a text
        Highlighter highlighter = new Highlighter(formatter, scorer);

        // It breaks text up into same-size texts but does not split up spans
        Fragmenter fragmenter = new SimpleSpanFragmenter(scorer);

        highlighter.setTextFragmenter(fragmenter);

        try {
            return highlighter.getBestFragment(analyzer, name, value);
        } catch (IOException | InvalidTokenOffsetsException e) {
            System.out.println("hightlighting went wrong");
            return value;
        } catch (IllegalArgumentException e) {
            System.err.println("hightlighting went wrong");
            System.err.println(e);
            return value;
        }
    }

    public void close() {
        try {
            reader.close();
        } catch (IOException e) {
        }
    }

    private long parseLongWithFallback(String val, long defaultValue) {
        long result;
        try {
            result = Long.parseLong(val);
        } catch (NumberFormatException ex) {
            result = defaultValue;
        }

        return result;
    }

    private long parseISO8601AsLong(String field, String val, long defaultValue) throws IOException {
        if (val == null || val.equals("")) {
            return defaultValue;
        }

        long result;
        try {

            val = TimeUtils.GetISO8601Z(val);
            // Parse the ISO 8601 string as an Instant (which gives us milliseconds since the epoch)
            Instant instant = Instant.parse(val);
            result = instant.toEpochMilli(); // Convert the Instant to milliseconds since epoch
        } catch (DateTimeParseException ex) {
            // If the parsing fails, return the default value
            throw new IllegalArgumentException("Specified time for " + field + " is not in ISO 8601 format: " + val);
        }
        return result;
    }

    public static class ScoredDocument {

        private Document document;

        private float score;

        public Document getDocument() {
            return document;
        }

        public void setDocument(Document document) {
            this.document = document;
        }

        public float getScore() {
            return score;
        }

        public void setScore(float score) {
            this.score = score;
        }
    }

    public class ScoreDocumentComparator implements Comparator<ScoredDocument> {

        @Override
        public int compare(ScoredDocument doc1, ScoredDocument doc2) {
            // Compare scores in descending order
            return Float.compare(doc2.getScore(), doc1.getScore());
        }
    }
}
