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
        FieldDefinition field = new FieldDefinition();
        field.setName(name);
        field.setQueries(List.of(queries));
        return field;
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
        FieldDefinition field = field("label", "SELECT * WHERE { ?s ?p ?o }", "ASK { ?s ?p ?o }");
        field.setType("fulltext");
        ValidationResult result = validate(field);
        assertEquals(3, result.getErrors().size());
    }

    @Test
    public void unknownTypeIsRejected() {
        FieldDefinition field = field("label");
        field.setType("fulltext");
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
    public void duplicateNamesInAFieldListAreRejected() {
        ConfigurationDocument document = new ConfigurationDocument();
        document.setFields(List.of(field("label"), field("label")));
        ValidationResult result = Validation.validateDocument(document);
        assertFalse(result.isValid());
        assertTrue(result.getErrors().toString().contains("label"));
    }

    @Test
    public void unknownFormatIsRejected() {
        SearchSettings settings = new SearchSettings();
        settings.setFormat("CSV");
        assertFalse(Validation.validateSearch(settings).isValid());

        settings.setFormat("json_full");
        assertTrue(Validation.validateSearch(settings).isValid());
        assertEquals("JSON_FULL", settings.getFormat());
    }

    @Test
    public void invalidBoostFormulaIsRejected() {
        SearchSettings settings = new SearchSettings();
        settings.setBoostFormula("ln(refCount +");
        assertFalse(Validation.validateSearch(settings).isValid());

        settings.setBoostFormula("ln(refCount + 1)");
        assertTrue(Validation.validateSearch(settings).getErrors().toString(), Validation.validateSearch(settings).isValid());
    }

    @Test
    public void fuzzyEditDistanceIsLimitedToTwo() {
        SearchSettings settings = new SearchSettings();
        settings.setFuzzyEditDistance(3);
        assertFalse(Validation.validateSearch(settings).isValid());
    }
}
