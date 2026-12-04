package org.dbpedia.lookup.server;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.net.http.HttpResponse;
import java.nio.file.Files;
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

    /** As in the README: curl -X PUT /api/config -H 'Content-Type: application/yaml' --data-binary @examples/... */
    @Test
    public void newFormatExamplesCanBeSentToARunningLookup() throws Exception {
        try (TestLookup lookup = TestLookup.start()) {
            for (String name : List.of("dbpedia.yml", "wikidata-people.yml", "ontology-files.yml", "databus-collection.yml")) {
                String yaml = Files.readString(Paths.get("examples", name));
                HttpResponse<String> response = lookup.put("/api/config", yaml, "application/yaml");

                assertEquals(name + ": " + response.body(), 200, response.statusCode());
                assertEquals(name, ConfigFile.read(Paths.get("examples", name).toString()).getConfiguration(),
                        ConfigFile.read(lookup.configFile().toString()).getConfiguration());
            }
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
