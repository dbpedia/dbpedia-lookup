package org.dbpedia.lookup.config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.List;

import org.junit.Test;

/** Tasks 1.3 and 1.4: validation of queries, fields, the field set and settings. */
public class ValidationTest {

    private static final String LABEL = "<http://www.w3.org/2000/01/rdf-schema#label>";

    private static FieldDefinition field(String name, String... queries) {
        return typed(name, null, queries);
    }

    private static FieldDefinition typed(String name, String type, String... queries) {
        return new FieldDefinition(name, type, null, java.util.Arrays.stream(queries).map(FieldQuery::of).toList());
    }

    private static SearchSettings search(String yaml) {
        try {
            return Json.readYaml(yaml, SearchSettings.class);
        } catch (java.io.IOException e) {
            throw new AssertionError(e);
        }
    }

    private static ValidationResult validate(FieldDefinition field) {
        return Validation.validateField(field);
    }

    @Test
    public void freeVariableNamesAreAccepted() {
        ValidationResult result = validate(field("label",
                "SELECT ?thing ?name WHERE { ?thing " + LABEL + " ?name . #VALUES# }"));

        assertTrue(result.getErrors().toString(), result.isValid());
        assertTrue(result.getWarnings().isEmpty());
        assertEquals("thing", Queries.documentVariable(
                "SELECT ?thing ?name WHERE { ?thing " + LABEL + " ?name . #VALUES# }"));
    }

    @Test
    public void placeholderOnASingleLineIsAccepted() {
        // #VALUES# would be a comment that swallows the closing brace if it were parsed as is
        ValidationResult result = validate(field("label", "SELECT ?s ?l WHERE { ?s " + LABEL + " ?l . #VALUES# }"));
        assertTrue(result.getErrors().toString(), result.isValid());
    }

    @Test
    public void wildcardProjectionIsRejected() {
        ValidationResult result = validate(field("label", "SELECT * WHERE { ?s " + LABEL + " ?l }"));
        assertFalse(result.isValid());
        assertTrue(result.getErrors().get(0).contains("label[0]"));
    }

    @Test
    public void wrongNumberOfVariablesIsRejected() {
        ValidationResult one = validate(field("label", "SELECT ?s WHERE { ?s " + LABEL + " ?l . #VALUES# }"));
        ValidationResult three = validate(field("label",
                "SELECT ?s ?l WHERE { ?s ?p ?o . #VALUES# }",
                "SELECT ?s ?l ?x WHERE { ?s " + LABEL + " ?l . #VALUES# }"));

        assertFalse(one.isValid());
        assertFalse(three.isValid());
        assertEquals(1, three.getErrors().size());
        assertTrue(three.getErrors().get(0), three.getErrors().get(0).contains("label[1]"));
    }

    @Test
    public void queryThatDoesNotParseIsRejectedWithTheParserMessage() {
        ValidationResult result = validate(field("label", "SELECT ?s ?l WHERE { ?s rdfs:label ?l "));
        assertFalse(result.isValid());
        assertTrue(result.getErrors().get(0).contains("label[0]"));
        assertTrue(result.getErrors().get(0).length() > "label[0]: ".length() + 10);
    }

    @Test
    public void notASelectQueryIsRejected() {
        assertFalse(validate(field("label", "ASK { ?s ?p ?o }")).isValid());
        assertFalse(validate(field("label", "CONSTRUCT { ?s ?p ?o } WHERE { ?s ?p ?o }")).isValid());
    }

    @Test
    public void missingPlaceholderGivesAWarning() {
        ValidationResult result = validate(field("label", "SELECT ?s ?l WHERE { ?s " + LABEL + " ?l }"));
        assertTrue(result.isValid());
        assertEquals(1, result.getWarnings().size());
        assertTrue(result.getWarnings().get(0).contains("label[0]"));
    }

    @Test
    public void allErrorsAreCollected() {
        FieldDefinition field = typed("label", "fulltext", "SELECT * WHERE { ?s ?p ?o }", "ASK { ?s ?p ?o }");
        ValidationResult result = validate(field);
        assertEquals(3, result.getErrors().size());
    }

    @Test
    public void unknownTypeIsRejected() {
        FieldDefinition field = typed("label", "fulltext");
        ValidationResult result = validate(field);
        assertFalse(result.isValid());
        assertTrue(result.getErrors().get(0).contains("label"));
        assertTrue(result.getErrors().get(0).contains("fulltext"));
    }

    @Test
    public void nameIsRequiredAndMustNotCollideWithRequestParameters() {
        assertFalse(validate(field(null)).isValid());
        assertFalse(validate(field("")).isValid());
        assertFalse(validate(field("format")).isValid());
        assertFalse(validate(field("maxResults")).isValid());
        assertFalse(validate(field("has space")).isValid());
        assertTrue(validate(field("birth_date-2.x")).isValid());
    }

    @Test
    public void documentIdFieldCannotHaveQueries() {
        assertTrue(validate(field("id")).isValid());
        assertFalse(validate(field("id", "SELECT ?s ?l WHERE { ?s " + LABEL + " ?l . #VALUES# }")).isValid());
    }

    @Test
    public void aFieldDefinedTwiceInAFileIsRejected() {
        try {
            Json.readYaml("fields:\n  label:\n    type: text\n  label:\n    type: string\n", LookupConfiguration.class);
            org.junit.Assert.fail("a duplicate key must be rejected");
        } catch (java.io.IOException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("label"));
        }
    }

    @Test
    public void queryWithoutSourceNeedsASingleDataSource() throws Exception {
        LookupConfiguration configuration = Json.readYaml("dataSources:\n"
                + "  a:\n    mode: sparql\n    sparqlEndpoint: http://example.org/a\n"
                + "  b:\n    mode: sparql\n    sparqlEndpoint: http://example.org/b\n"
                + "fields:\n  label:\n    queries:\n"
                + "      - \"SELECT ?s ?l WHERE { ?s ?p ?l . #VALUES# }\"\n"
                + "      - source: c\n        query: \"SELECT ?s ?l WHERE { ?s ?p ?l . #VALUES# }\"\n",
                LookupConfiguration.class);

        ValidationResult result = Validation.validateConfiguration(configuration);

        assertTrue(result.getErrors().toString(), result.getErrors().toString().contains("label[0]"));
        assertTrue(result.getErrors().toString(), result.getErrors().toString().contains("'c'"));
    }

    @Test
    public void unknownFormatIsRejected() {
        assertFalse(Validation.validateSearch(search("format: CSV")).isValid());

        SearchSettings settings = search("format: json_full");
        assertTrue(Validation.validateSearch(settings).isValid());
        assertEquals("JSON_FULL", settings.format());
    }

    @Test
    public void invalidBoostFormulaIsRejected() {
        assertFalse(Validation.validateSearch(search("boostFormula: ln(refCount +")).isValid());

        SearchSettings settings = search("boostFormula: ln(refCount + 1)");
        assertTrue(Validation.validateSearch(settings).getErrors().toString(), Validation.validateSearch(settings).isValid());
    }

    @Test
    public void fuzzyEditDistanceIsLimitedToTwo() {
        assertFalse(Validation.validateSearch(search("fuzzyEditDistance: 3")).isValid());
    }
}
