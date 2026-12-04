package org.dbpedia.lookup.server;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.nio.file.Paths;
import java.util.List;

import org.junit.Test;

import com.fasterxml.jackson.databind.JsonNode;

/** The configurations in examples/ are valid, and the offline example indexes its data. */
public class ExamplesTest {

    @Test
    public void newFormatExamplesAreValid() throws Exception {
        for (String name : List.of("dbpedia.yml", "wikidata-people.yml", "ontology-files.yml", "databus-collection.yml")) {
            ConfigFile file = ConfigFile.read(Paths.get("examples", name).toString());
            assertFalse(name, file.isLegacy());
            assertFalse(name, file.getConfiguration().fields().isEmpty());
        }
    }

    @Test
    public void legacyExamplesAreTranslated() throws Exception {
        for (String name : List.of("config.yml", "config-nofields.yml")) {
            assertTrue(name, ConfigFile.read(Paths.get("examples", name).toString()).isLegacy());
        }
    }

    @Test
    public void ontologyExampleIndexesTheExampleData() throws Exception {
        StartupOptions options = new StartupOptions().setConfigFile(Paths.get("examples", "ontology-files.yml").toString());
        try (TestLookup lookup = TestLookup.start(options)) {
            JsonNode report = TestLookup.json(lookup.form("/api/index/rebuild"));
            assertEquals(report.toString(), "success", report.get("status").asText());
            assertTrue(report.get("documents").get("written").asInt() > 1000);

            JsonNode result = lookup.search("query", "biogas");
            assertTrue(result.get("docs").size() > 0);
        }
    }
}
