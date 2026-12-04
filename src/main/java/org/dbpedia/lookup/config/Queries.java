package org.dbpedia.lookup.config;

import java.util.Collection;
import java.util.regex.Pattern;

import org.apache.jena.query.Query;
import org.apache.jena.query.QueryFactory;
import org.apache.jena.sparql.core.Var;

/**
 * Helpers for the SPARQL queries of a field. A query returns key and value by position: the
 * first projected variable is the document URI, the second the value. The placeholder
 * {@code #VALUES#} marks where Lookup inserts a VALUES clause that restricts the query to the
 * documents of an index run.
 */
public final class Queries {

    public static final String PLACEHOLDER = "#VALUES#";

    /** Characters that may not appear in an IRI written as {@code <...>} in SPARQL. */
    private static final Pattern INVALID_IRI_CHARACTERS = Pattern.compile("[\\s<>\"{}|^`\\\\]");

    private static final Pattern SCHEME = Pattern.compile("^[A-Za-z][A-Za-z0-9+.-]*:.+");

    private Queries() {
    }

    public static boolean hasPlaceholder(String query) {
        return query.contains(PLACEHOLDER);
    }

    /** Parses the query with the placeholder removed. Throws Jena's QueryException on errors. */
    public static Query parse(String query) {
        return QueryFactory.create(query.replace(PLACEHOLDER, ""));
    }

    /** The name of the first projected variable, i.e. the document variable. */
    public static String documentVariable(String query) {
        Var var = parse(query).getProjectVars().get(0);
        return var.getVarName();
    }

    /**
     * The query to execute: the placeholder replaced by a VALUES clause on the document variable,
     * or removed when {@code values} is null or empty.
     */
    public static String expand(String query, Collection<String> values) {
        if (!hasPlaceholder(query)) {
            return query;
        }
        if (values == null || values.isEmpty()) {
            return query.replace(PLACEHOLDER, "");
        }
        StringBuilder clause = new StringBuilder("VALUES ?").append(documentVariable(query)).append(" {");
        for (String value : values) {
            clause.append(" <").append(value).append(">");
        }
        clause.append(" }");
        return query.replace(PLACEHOLDER, clause.toString());
    }

    /** True if the value can be written as an absolute IRI in a VALUES clause. */
    public static boolean isValidValue(String value) {
        return value != null && SCHEME.matcher(value).matches() && !INVALID_IRI_CHARACTERS.matcher(value).find();
    }
}
