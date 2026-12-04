package org.dbpedia.lookup.config;

import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import org.apache.jena.query.Query;
import org.apache.jena.query.QueryException;
import org.apache.lucene.expressions.js.JavascriptCompiler;
import org.dbpedia.lookup.Constants;

/**
 * Validation of fields, settings and whole configuration documents. Every check adds a message
 * to the result instead of stopping at the first problem, so a client sees all errors at once.
 */
public final class Validation {

    public static final Set<String> FIELD_TYPES = Set.of(
            Constants.CONFIG_FIELD_TYPE_TEXT,
            Constants.CONFIG_FIELD_TYPE_STRING,
            Constants.CONFIG_FIELD_TYPE_URI,
            Constants.CONFIG_FIELD_TYPE_NGRAM,
            Constants.CONFIG_FIELD_TYPE_NUMERIC,
            Constants.CONFIG_FIELD_TYPE_TIME,
            Constants.CONFIG_FIELD_TYPE_GEO,
            Constants.CONFIG_FIELD_TYPE_STORED,
            Constants.CONFIG_FIELD_TYPE_STORED_SORTED,
            Constants.CONFIG_FIELD_TYPE_JOIN);

    public static final Set<String> FORMATS = Set.of(
            SearchSettings.FORMAT_XML, SearchSettings.FORMAT_JSON,
            SearchSettings.FORMAT_JSON_FULL, SearchSettings.FORMAT_JSON_RAW);

    public static final Set<String> MODES = Set.of(
            DataSource.MODE_SPARQL, DataSource.MODE_TDB, DataSource.MODE_TDB_BUILD, DataSource.MODE_MEMORY);

    /** Search request parameters a field name would collide with. */
    public static final Set<String> RESERVED_NAMES = Set.of(
            "query", "QueryString", "join", "format", "maxResults", "minScore",
            "exactMatchBoost", "prefixMatchBoost", "fuzzyMatchBoost", "fuzzyEditDistance", "fuzzyPrefixLength");

    private static final Pattern NAME = Pattern.compile("^[A-Za-z_][A-Za-z0-9_.-]*$");

    private Validation() {
    }

    public static ValidationResult validateField(FieldDefinition field) {
        ValidationResult result = new ValidationResult();
        String name = field.name();
        String label = name == null || name.isEmpty() ? "field" : name;

        if (name == null || name.isEmpty()) {
            result.addError("field: name is required");
        } else if (!NAME.matcher(name).matches()) {
            result.addError(label + ": name must start with a letter or _ and contain only letters, digits, _, . and -");
        } else if (RESERVED_NAMES.contains(name)) {
            result.addError(label + ": name is reserved for the search parameter of the same name");
        }

        if (field.type() == null || !FIELD_TYPES.contains(field.type())) {
            result.addError(label + ": unknown type '" + field.type() + "', use one of " + sorted(FIELD_TYPES));
        }

        SearchDefaults search = field.search();
        if (Float.isNaN(search.weight()) || Float.isInfinite(search.weight())) {
            result.addError(label + ": search.weight must be a finite number");
        }
        for (String alias : search.aliases()) {
            if (alias == null || !NAME.matcher(alias).matches() || RESERVED_NAMES.contains(alias)) {
                result.addError(label + ": invalid alias '" + alias + "'");
            }
        }

        if (Constants.FIELD_DOCUMENT_ID.equals(name) && !field.queries().isEmpty()) {
            result.addError(label + ": the field 'id' holds the document URI and is filled by Lookup, it cannot have queries");
        }

        List<FieldQuery> queries = field.queries();
        for (int i = 0; i < queries.size(); i++) {
            FieldQuery query = queries.get(i);
            String position = label + "[" + i + "]";
            if (query == null) {
                result.addError(position + ": query is empty");
                continue;
            }
            if (query.source() != null && !NAME.matcher(query.source()).matches()) {
                result.addError(position + ": invalid source name '" + query.source() + "'");
            }
            validateQuery(position, query.query(), result);
        }
        return result;
    }

    /** Checks a name used as a key in {@code dataSources} or {@code fields} and as a path segment. */
    public static ValidationResult validateName(String kind, String name) {
        ValidationResult result = new ValidationResult();
        if (name == null || !NAME.matcher(name).matches()) {
            result.addError(kind + " '" + name + "': a name must start with a letter or _ and contain only letters, digits, _, . and -");
        }
        return result;
    }

    /**
     * Checks that every query can find its data source: a named {@code source} must exist, and a
     * query without one needs at most one data source to run against.
     */
    public static ValidationResult validateReferences(LookupConfiguration configuration) {
        ValidationResult result = new ValidationResult();
        Map<String, DataSource> sources = configuration.dataSources();
        for (FieldDefinition field : configuration.fieldList()) {
            List<FieldQuery> queries = field.queries();
            for (int i = 0; i < queries.size(); i++) {
                FieldQuery query = queries.get(i);
                if (query == null) {
                    continue;
                }
                String position = field.name() + "[" + i + "]";
                if (query.source() != null && !sources.containsKey(query.source())) {
                    result.addError(position + ": unknown data source '" + query.source() + "', define it with PUT /api/config/dataSources/"
                            + query.source() + " or use one of " + sources.keySet());
                } else if (query.source() == null && sources.size() > 1) {
                    result.addError(position + ": there are several data sources " + sources.keySet()
                            + ", name the one this query runs against with source");
                }
            }
        }
        return result;
    }

    private static void validateQuery(String position, String query, ValidationResult result) {
        if (query == null || query.isBlank()) {
            result.addError(position + ": query is empty");
            return;
        }
        Query parsed;
        try {
            parsed = Queries.parse(query);
        } catch (QueryException e) {
            result.addError(position + ": the query does not parse: " + e.getMessage().trim());
            return;
        }
        if (!parsed.isSelectType()) {
            result.addError(position + ": only SELECT queries are allowed");
            return;
        }
        if (parsed.isQueryResultStar()) {
            result.addError(position + ": SELECT * is not allowed, project exactly two variables (document, value)");
            return;
        }
        int count = parsed.getProjectVars().size();
        if (count != 2) {
            result.addError(position + ": the query projects " + count
                    + " variables, it must project exactly two (document, value)");
            return;
        }
        if (!Queries.hasPlaceholder(query)) {
            result.addWarning(position + ": no " + Queries.PLACEHOLDER
                    + ", the query cannot be restricted to the documents of an index run");
            return;
        }
        try {
            Queries.parse(Queries.expand(query, List.of("urn:lookup:check")));
        } catch (QueryException e) {
            result.addError(position + ": " + Queries.PLACEHOLDER
                    + " is in a place where a VALUES clause is not allowed: " + e.getMessage().trim());
        }
    }

    public static ValidationResult validateDataSource(String name, DataSource dataSource) {
        ValidationResult result = validateName("data source", name);
        String prefix = "dataSources." + name + ".";
        if (dataSource == null) {
            result.addError("dataSources." + name + ": the definition is empty");
            return result;
        }
        String mode = dataSource.mode();

        if (mode == null || !MODES.contains(mode)) {
            result.addError(prefix + "mode: unknown mode '" + mode + "', use one of " + sorted(MODES));
            return result;
        }

        switch (mode) {
            case DataSource.MODE_SPARQL:
                if (!isHttpUrl(dataSource.sparqlEndpoint())) {
                    result.addError(prefix + "sparqlEndpoint: mode sparql needs an http or https URL");
                }
                break;
            case DataSource.MODE_TDB:
                requirePath(dataSource.tdbPath(), prefix + "tdbPath", mode, result);
                break;
            case DataSource.MODE_TDB_BUILD:
                requirePath(dataSource.tdbPath(), prefix + "tdbPath", mode, result);
                requireFiles(dataSource, prefix, mode, result);
                break;
            case DataSource.MODE_MEMORY:
                requireFiles(dataSource, prefix, mode, result);
                break;
            default:
                break;
        }
        return result;
    }

    private static void requirePath(String value, String key, String mode, ValidationResult result) {
        if (value == null || value.isBlank()) {
            result.addError(key + ": mode " + mode + " needs a path");
        }
    }

    private static void requireFiles(DataSource dataSource, String prefix, String mode, ValidationResult result) {
        boolean hasData = dataSource.dataPath() != null && !dataSource.dataPath().isBlank();
        boolean hasCollection = dataSource.collectionUri() != null && !dataSource.collectionUri().isBlank();
        if (!hasData && !hasCollection) {
            result.addError(prefix + "dataPath: mode " + mode + " needs dataPath or collectionUri");
        }
        if (hasCollection && !isHttpUrl(dataSource.collectionUri())) {
            result.addError(prefix + "collectionUri: must be an http or https URL");
        }
    }

    private static boolean isHttpUrl(String value) {
        if (value == null) {
            return false;
        }
        try {
            URI uri = new URI(value);
            return ("http".equals(uri.getScheme()) || "https".equals(uri.getScheme())) && uri.getHost() != null;
        } catch (Exception e) {
            return false;
        }
    }

    public static ValidationResult validateSearch(SearchSettings search) {
        ValidationResult result = new ValidationResult();
        if (search.format() == null || !FORMATS.contains(search.format())) {
            result.addError("search.format: unknown format '" + search.format() + "', use one of " + sorted(FORMATS));
        }
        if (search.fuzzyEditDistance() < 0 || search.fuzzyEditDistance() > 2) {
            result.addError("search.fuzzyEditDistance: must be 0, 1 or 2");
        }
        if (search.fuzzyPrefixLength() < 0) {
            result.addError("search.fuzzyPrefixLength: must not be negative");
        }
        if (search.maxResults() < 0) {
            result.addError("search.maxResults: must not be negative");
        }
        if (search.maxResultsCap() < 0) {
            result.addError("search.maxResultsCap: must not be negative");
        }
        if (search.boostFormula() != null) {
            try {
                JavascriptCompiler.compile(search.boostFormula());
            } catch (Exception e) {
                result.addError("search.boostFormula: does not parse: " + e.getMessage());
            }
        }
        return result;
    }

    /**
     * Validates a whole configuration: data sources, search settings, every field, and that every
     * query finds its data source. Names are unique because they are keys.
     */
    public static ValidationResult validateConfiguration(LookupConfiguration configuration) {
        ValidationResult result = new ValidationResult();
        configuration.dataSources().forEach((name, source) -> result.merge(validateDataSource(name, source)));
        result.merge(validateSearch(configuration.search()));
        for (FieldDefinition field : configuration.fieldList()) {
            result.merge(validateField(field));
        }
        if (result.isValid()) {
            result.merge(validateReferences(configuration));
        }
        return result;
    }

    private static String sorted(Set<String> values) {
        return values.stream().sorted().toList().toString();
    }
}
