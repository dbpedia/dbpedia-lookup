package org.dbpedia.lookup.config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.List;

import org.junit.Test;

/** Tasks 1.1 and 1.2: field, search defaults and settings model. */
public class ConfigurationModelTest {

    @Test
    public void fieldFromYamlEqualsFieldFromJson() throws Exception {
        String yaml = """
                name: label
                type: text
                search:
                  weight: 10
                  queryByDefault: true
                  aliases: [name]
                queries:
                  - |
                    SELECT ?s ?l WHERE { ?s <http://www.w3.org/2000/01/rdf-schema#label> ?l . #VALUES# }
                """;
        String json = """
                {"name":"label","type":"text","search":{"weight":10,"queryByDefault":true,"aliases":["name"]},
                 "queries":["SELECT ?s ?l WHERE { ?s <http://www.w3.org/2000/01/rdf-schema#label> ?l . #VALUES# }\\n"]}
                """;

        FieldDefinition fromYaml = Json.readYaml(yaml, FieldDefinition.class);
        FieldDefinition fromJson = Json.readYaml(json, FieldDefinition.class);

        assertEquals(Json.canonical(fromYaml), Json.canonical(fromJson));
        assertEquals(10f, fromYaml.search().weight(), 0f);
        assertEquals(List.of("name"), fromYaml.search().aliases());
    }

    @Test
    public void omittedSearchValuesTakeDefaults() throws Exception {
        FieldDefinition field = Json.readYaml("name: comment\n", FieldDefinition.class);
        SearchDefaults search = field.search();

        assertEquals("text", field.type());
        assertEquals(1f, search.weight(), 0f);
        assertTrue(search.tokenize());
        assertFalse(search.queryByDefault());
        assertFalse(search.required());
        assertFalse(search.exact());
        assertFalse(search.allowPartialMatch());
        assertFalse(search.highlight());
        assertTrue(search.aliases().isEmpty());
        assertTrue(field.queries().isEmpty());
    }

    @Test
    public void searchSettingsDefaultsFindDocuments() throws Exception {
        SearchSettings settings = Json.readYaml("{}", SearchSettings.class);

        assertEquals(10f, settings.exactMatchBoost(), 0f);
        assertEquals(7f, settings.prefixMatchBoost(), 0f);
        assertEquals(1f, settings.fuzzyMatchBoost(), 0f);
        assertEquals(2, settings.fuzzyEditDistance());
        assertEquals(2, settings.fuzzyPrefixLength());
        assertEquals(100, settings.maxResults());
        assertEquals(0, settings.maxResultsCap());
        assertEquals(0f, settings.minScore(), 0f);
        assertEquals("JSON", settings.format());
        assertNull(settings.boostFormula());
    }

    @Test
    public void legacyDefaultsMatchLookup1() {
        SearchSettings settings = SearchSettings.LEGACY;

        assertEquals(0f, settings.exactMatchBoost(), 0f);
        assertEquals(0, settings.maxResults());
        assertEquals(0, settings.fuzzyEditDistance());
        assertEquals(0, settings.fuzzyPrefixLength());
        assertEquals("XML", settings.format());
    }

    @Test
    public void eachDataSourceModeNeedsItsValues() {
        assertValid(dataSource("mode: sparql\nsparqlEndpoint: http://example.org/sparql\n"));
        assertInvalid(dataSource("mode: sparql\n"), "sparqlEndpoint");
        assertInvalid(dataSource("mode: sparql\nsparqlEndpoint: not-a-url\n"), "sparqlEndpoint");

        assertValid(dataSource("mode: tdb\ntdbPath: /data/tdb\n"));
        assertInvalid(dataSource("mode: tdb\n"), "tdbPath");

        assertValid(dataSource("mode: tdb_build\ntdbPath: /data/tdb\ndataPath: /data/files\n"));
        assertValid(dataSource("mode: tdb_build\ntdbPath: /data/tdb\ncollectionUri: https://databus.example.org/c\n"));
        assertInvalid(dataSource("mode: tdb_build\ntdbPath: /data/tdb\n"), "dataPath");
        assertInvalid(dataSource("mode: tdb_build\ndataPath: /data/files\n"), "tdbPath");

        assertValid(dataSource("mode: memory\ndataPath: /data/files\n"));
        assertInvalid(dataSource("mode: memory\n"), "dataPath");

        assertInvalid(dataSource("mode: ftp\n"), "mode");
        assertInvalid(dataSource("sparqlEndpoint: http://example.org/sparql\n"), "mode");
    }

    private static DataSource dataSource(String yaml) {
        try {
            return Json.readYaml(yaml, DataSource.class);
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    private static void assertValid(DataSource dataSource) {
        ValidationResult result = Validation.validateDataSource("main", dataSource);
        assertTrue(result.getErrors().toString(), result.isValid());
    }

    private static void assertInvalid(DataSource dataSource, String mentioned) {
        ValidationResult result = Validation.validateDataSource("main", dataSource);
        assertFalse("expected an error about " + mentioned, result.isValid());
        assertTrue(result.getErrors().toString(), result.getErrors().toString().contains(mentioned));
    }
}
