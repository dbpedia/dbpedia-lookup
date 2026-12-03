package org.dbpedia.lookup.server;

import static org.dbpedia.lookup.server.TestLookup.json;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import org.dbpedia.lookup.config.ConfigurationException;
import org.junit.Test;

import com.fasterxml.jackson.databind.JsonNode;

/** Scenarios of the server-startup spec: plain start, persistence, -c files old and new. */
public class StartupTest {

    static final String NEW_FORMAT = "dataSources:\n"
            + "  example:\n"
            + "    mode: sparql\n"
            + "    sparqlEndpoint: http://example.org/sparql\n"
            + "search:\n"
            + "  maxResults: 25\n"
            + "fields:\n"
            + "  label:\n"
            + "    type: text\n"
            + "    search:\n"
            + "      queryByDefault: true\n"
            + "    queries:\n"
            + "      - source: example\n"
            // Quote queries: in YAML a # after a space starts a comment
            + "        query: \"SELECT ?s ?l WHERE { ?s <http://www.w3.org/2000/01/rdf-schema#label> ?l . #VALUES# }\"\n";

    private static Path file(String content) throws Exception {
        Path file = Files.createTempFile("lookup", ".yml");
        Files.writeString(file, content);
        return file;
    }

    private static String etag(HttpResponse<String> response) {
        return response.headers().firstValue("ETag").orElseThrow();
    }

    @Test
    public void plainStart() throws Exception {
        try (TestLookup lookup = TestLookup.start()) {
            assertEquals("{ }", lookup.get("/api/config/fields").body().trim());
            assertEquals(200, lookup.get("/api/config").statusCode());
            assertEquals("{\"docs\":[]}", lookup.get("/api/search?query=x").body().trim());
            assertFalse("no file until the first change", Files.exists(lookup.configFile()));
        }
    }

    @Test
    public void changesAreWrittenToTheConfigFile() throws Exception {
        try (TestLookup lookup = TestLookup.start()) {
            lookup.createField(FieldsApiTest.LABEL);
            lookup.put("/api/config/search", "{\"maxResults\":5}");

            ConfigFile file = ConfigFile.read(lookup.configFile().toString());
            assertTrue(file.getDocument().getFields().containsKey("label"));
            assertEquals(5, file.getDocument().getSearch().getMaxResults());
            assertTrue(Files.readString(lookup.configFile()).startsWith("# DBpedia Lookup configuration."));

            assertEquals(204, lookup.delete("/api/config/fields/label").statusCode());
            assertTrue(ConfigFile.read(lookup.configFile().toString()).getDocument().getFields().isEmpty());
        }
    }

    @Test
    public void longQueriesStayOnOneLineInTheConfigFile() throws Exception {
        String query = "SELECT ?resource ?label WHERE { ?resource <http://www.w3.org/2000/01/rdf-schema#label> ?label . "
                + "FILTER(lang(?label) = 'en') #VALUES# }";
        try (TestLookup lookup = TestLookup.start()) {
            lookup.memoryDataSource(TestLookup.turtle(IndexingTest.DATA));
            assertEquals(201, lookup.put("/api/config/fields/label",
                    "{\"queries\":[\"" + query + "\"]}").statusCode());

            assertTrue(Files.readString(lookup.configFile()), Files.readString(lookup.configFile()).contains(query));
        }
    }

    @Test
    public void configFileInTheDataDirectoryIsReadAtStartup() throws Exception {
        Path data = Files.createTempDirectory("lookup-data");
        Files.writeString(data.resolve(StartupOptions.CONFIG_FILE), NEW_FORMAT);

        try (TestLookup lookup = TestLookup.start(data, new StartupOptions())) {
            assertEquals(200, lookup.get("/api/config/fields/label").statusCode());
            assertEquals(25, json(lookup.get("/api/config/search")).get("maxResults").asInt());
        }
    }

    @Test
    public void fileEditedWhileStoppedIsReadAtTheNextStart() throws Exception {
        TestLookup lookup = TestLookup.start();
        lookup.createField("{\"name\":\"before\"}");
        lookup.server.stop();
        Files.writeString(lookup.configFile(), NEW_FORMAT);

        try (TestLookup restarted = TestLookup.start(lookup.dataPath, new StartupOptions())) {
            assertEquals(404, restarted.get("/api/config/fields/before").statusCode());
            assertEquals(200, restarted.get("/api/config/fields/label").statusCode());
        }
    }

    @Test
    public void failedWriteChangesNothing() throws Exception {
        try (TestLookup lookup = TestLookup.start()) {
            // A non-empty directory where the file should go cannot be replaced
            Files.createDirectories(lookup.configFile());
            Files.writeString(lookup.configFile().resolve("blocker"), "x");

            HttpResponse<String> response = lookup.putField(FieldsApiTest.LABEL);

            assertEquals(response.body(), 500, response.statusCode());
            assertEquals(404, lookup.get("/api/config/fields/label").statusCode());
        }
    }

    @Test
    public void restartKeepsTheConfigurationAndETags() throws Exception {
        TestLookup lookup = TestLookup.start();
        lookup.createField(FieldsApiTest.LABEL);
        lookup.put("/api/config/dataSources/example", ConfigApiTest.SPARQL);
        lookup.put("/api/config/search", "{\"maxResults\":5}");
        HttpResponse<String> fields = lookup.get("/api/config/fields");
        HttpResponse<String> settings = lookup.get("/api/config");

        try (TestLookup restarted = lookup.restart()) {
            HttpResponse<String> fieldsAfter = restarted.get("/api/config/fields");
            HttpResponse<String> settingsAfter = restarted.get("/api/config");
            assertEquals(fields.body(), fieldsAfter.body());
            assertEquals(settings.body(), settingsAfter.body());
            assertEquals(etag(fields), etag(fieldsAfter));
            assertEquals(etag(settings), etag(settingsAfter));
        }
    }

    @Test
    public void configurationWithoutDocumentsSurvivesRestart() throws Exception {
        TestLookup lookup = TestLookup.start();
        lookup.createField("{\"name\":\"only\"}");

        try (TestLookup restarted = lookup.restart()) {
            assertEquals(200, restarted.get("/api/config/fields/only").statusCode());
        }
    }

    @Test
    public void clearKeepsTheConfigurationAcrossRestarts() throws Exception {
        TestLookup lookup = TestLookup.start();
        lookup.memoryDataSource(TestLookup.turtle(IndexingTest.DATA));
        lookup.createField(IndexingTest.LABEL_FIELD);
        assertEquals(200, lookup.form("/api/index/rebuild").statusCode());
        assertEquals(200, lookup.form("/api/index/clear").statusCode());

        try (TestLookup restarted = lookup.restart()) {
            assertEquals(200, restarted.get("/api/config/fields/label").statusCode());
            assertEquals("memory", json(restarted.get("/api/config/dataSources/" + TestLookup.SOURCE)).get("mode").asText());
        }
    }

    @Test
    public void configurationChangedDuringARunIsStored() throws Exception {
        TestLookup lookup = TestLookup.start();
        lookup.memoryDataSource(TestLookup.turtle(IndexingTest.DATA));
        lookup.createField(IndexingTest.LABEL_FIELD);
        Thread run = new Thread(() -> {
            try {
                lookup.form("/api/index/rebuild");
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
        run.start();
        lookup.createField("{\"name\":\"late\"}");
        run.join();

        try (TestLookup restarted = lookup.restart()) {
            assertEquals(200, restarted.get("/api/config/fields/late").statusCode());
        }
    }

    @Test
    public void deprecatedDashCIsCopiedToTheDataDirectory() throws Exception {
        TestLookup lookup = TestLookup.start(new StartupOptions().setConfigFile(file(NEW_FORMAT).toString()));
        assertEquals(200, lookup.get("/api/config/fields/label").statusCode());
        assertEquals(25, json(lookup.get("/api/config/search")).get("maxResults").asInt());
        assertEquals("http://example.org/sparql", json(lookup.get("/api/config/dataSources/example")).get("sparqlEndpoint").asText());
        assertTrue(Files.exists(lookup.configFile()));

        // Copied to config.yml: still there after a restart without -c
        try (TestLookup restarted = lookup.restart()) {
            assertEquals(200, restarted.get("/api/config/fields/label").statusCode());
        }
    }

    @Test
    public void configFileWinsOverDashC() throws Exception {
        TestLookup lookup = TestLookup.start();
        lookup.createField("{\"name\":\"stored\"}");
        lookup.server.stop();

        try (TestLookup restarted = TestLookup.start(lookup.dataPath,
                new StartupOptions().setConfigFile(file(NEW_FORMAT).toString()))) {
            assertEquals(200, restarted.get("/api/config/fields/stored").statusCode());
            assertEquals(404, restarted.get("/api/config/fields/label").statusCode());
        }
    }

    @Test
    public void invalidFileStopsTheStart() throws Exception {
        String invalid = NEW_FORMAT.replace("SELECT ?s ?l WHERE", "SELECT ?s ?l ?x WHERE");
        try {
            TestLookup.start(new StartupOptions().setConfigFile(file(invalid).toString())).close();
            fail("an invalid file must stop the start");
        } catch (ConfigurationException e) {
            assertTrue(e.getResult().getErrors().toString(), e.getResult().getErrors().toString().contains("label[0]"));
        }
    }

    @Test
    public void existingInstallationStarts() throws Exception {
        Path config = Paths.get("examples", "config.yml").toAbsolutePath();
        try (TestLookup lookup = TestLookup.start(new StartupOptions().setConfigFile(config.toString()))) {
            JsonNode fields = json(lookup.get("/api/config/fields"));
            assertEquals(5, fields.size());
            JsonNode label = json(lookup.get("/api/config/fields/label"));
            assertEquals(0, label.get("queries").size());
            assertTrue(label.get("search").get("highlight").asBoolean());
            JsonNode search = json(lookup.get("/api/config/search"));
            assertEquals(10000, search.get("maxResults").asInt());
            assertEquals(0.1, search.get("minScore").asDouble(), 1e-6);
            assertEquals("{ }", lookup.get("/api/config/dataSources").body().trim());
            assertEquals(200, lookup.get("/api/search?query=x").statusCode());
        }
    }

    @Test
    public void oldConfigKeepsItsSearchBehaviour() throws Exception {
        String old = "version: \"1.0\"\nindexPath: ./index\nlookupFields:\n"
                + "  - name: label\n    type: string\n    weight: 10\n    exact: true\n"
                + "  - name: other\n";
        ConfigFile file = ConfigFile.read(file(old).toString());

        assertTrue(file.isLegacy());
        try (TestLookup lookup = TestLookup.start(new StartupOptions().setConfigFile(file(old).toString()))) {
            JsonNode label = json(lookup.get("/api/config/fields/label"));
            assertEquals("string", label.get("type").asText());
            assertEquals(10, label.get("search").get("weight").asInt());
            assertTrue(label.get("search").get("exact").asBoolean());
            assertEquals(0, label.get("queries").size());

            JsonNode other = json(lookup.get("/api/config/fields/other"));
            assertEquals("old default weight", 0, other.get("search").get("weight").asInt());
            JsonNode search = json(lookup.get("/api/config/search"));
            assertEquals("XML", search.get("format").asText());
            assertEquals(0, search.get("maxResults").asInt());
            assertEquals(0, search.get("exactMatchBoost").asInt());
            assertEquals(0, search.get("fuzzyEditDistance").asInt());
        }
    }

    @Test
    public void oldConfigWithoutFields() throws Exception {
        ConfigFile file = ConfigFile.read(file("indexPath: ./index\nmaxResults: 5\n").toString());

        assertTrue(file.isLegacy());
        assertTrue(file.getDocument().getFields().isEmpty());
        assertEquals(5, file.getDocument().getSearch().getMaxResults());
    }

    @Test
    public void oldStartupOptionsFillUnsetOptions() throws Exception {
        ConfigFile file = ConfigFile.read(Paths.get("examples", "config.yml").toAbsolutePath().toString());
        StartupOptions options = new StartupOptions().setIndexPath("/explicit");

        file.applyLegacyOptions(options);

        assertEquals("explicit options win", "/explicit", options.getIndexPath());
        assertEquals(1000000, options.getMaxBufferedDocs());
        assertEquals(100, options.getLogInterval());
    }

    @Test
    public void newFormatIsNotLegacy() throws Exception {
        assertFalse(ConfigFile.read(file(NEW_FORMAT).toString()).isLegacy());
    }

    @Test
    public void maxBufferedDocsReachesTheWriter() throws Exception {
        try (TestLookup lookup = TestLookup.start(new StartupOptions().setMaxBufferedDocs(100000))) {
            assertEquals(100000, lookup.server.getIndex().getWriter().getConfig().getMaxBufferedDocs());
        }
    }

    @Test
    public void noConfigFileMeansNoDataSource() throws Exception {
        try (TestLookup lookup = TestLookup.start()) {
            assertTrue(lookup.server.getStore().get().getDataSourceMap().isEmpty());
        }
    }
}
