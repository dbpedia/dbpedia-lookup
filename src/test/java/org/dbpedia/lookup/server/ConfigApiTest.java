package org.dbpedia.lookup.server;

import static org.dbpedia.lookup.server.TestLookup.json;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import com.fasterxml.jackson.databind.JsonNode;

/** Scenarios of the settings-configuration spec over HTTP, on /api/config. */
public class ConfigApiTest {

    static final String SPARQL = "{\"mode\":\"sparql\",\"sparqlEndpoint\":\"http://example.org/sparql\"}";

    private TestLookup lookup;

    @Before
    public void setUp() throws Exception {
        lookup = TestLookup.start();
    }

    @After
    public void tearDown() throws Exception {
        lookup.close();
    }

    private static List<String> names(JsonNode map) {
        List<String> names = new ArrayList<>();
        map.fieldNames().forEachRemaining(names::add);
        return names;
    }

    @Test
    public void wholeConfiguration() throws Exception {
        HttpResponse<String> response = lookup.get("/api/config");
        JsonNode settings = json(response);

        assertEquals(200, response.statusCode());
        assertTrue(response.headers().firstValue("ETag").isPresent());
        List<String> keys = new ArrayList<>();
        settings.fieldNames().forEachRemaining(keys::add);
        assertEquals(List.of("dataSources", "search", "fields"), keys);
    }

    @Test
    public void defaults() throws Exception {
        JsonNode search = json(lookup.get("/api/config/search"));

        assertEquals(10, search.get("exactMatchBoost").asInt());
        assertEquals(7, search.get("prefixMatchBoost").asInt());
        assertEquals(1, search.get("fuzzyMatchBoost").asInt());
        assertEquals(2, search.get("fuzzyEditDistance").asInt());
        assertEquals(2, search.get("fuzzyPrefixLength").asInt());
        assertEquals(100, search.get("maxResults").asInt());
        assertEquals(0, search.get("maxResultsCap").asInt());
        assertEquals("JSON", search.get("format").asText());
    }

    @Test
    public void sparqlDataSource() throws Exception {
        HttpResponse<String> response = lookup.put("/api/config/dataSources/dbpedia", SPARQL);

        assertEquals(201, response.statusCode());
        assertEquals("/api/config/dataSources/dbpedia", response.headers().firstValue("Location").get());
        HttpResponse<String> read = lookup.get("/api/config/dataSources/dbpedia");
        assertEquals(200, read.statusCode());
        assertTrue(read.headers().firstValue("ETag").isPresent());
        assertEquals("http://example.org/sparql", json(read).get("sparqlEndpoint").asText());
        assertEquals(200, lookup.put("/api/config/dataSources/dbpedia", SPARQL).statusCode());
    }

    @Test
    public void dataSourcesAreAMapByName() throws Exception {
        lookup.put("/api/config/dataSources/dbpedia", SPARQL);
        lookup.put("/api/config/dataSources/local", "{\"mode\":\"tdb\",\"tdbPath\":\"/data/tdb\"}");

        JsonNode all = json(lookup.get("/api/config/dataSources"));

        assertEquals(List.of("dbpedia", "local"), names(all));
        assertEquals("tdb", all.get("local").get("mode").asText());
    }

    @Test
    public void noDataSourceIs404() throws Exception {
        assertEquals(404, lookup.get("/api/config/dataSources/dbpedia").statusCode());
        assertEquals("{ }", lookup.get("/api/config/dataSources").body().trim());
    }

    @Test
    public void missingValueForModeKeepsPrevious() throws Exception {
        lookup.put("/api/config/dataSources/dbpedia", SPARQL);

        HttpResponse<String> response = lookup.put("/api/config/dataSources/dbpedia", "{\"mode\":\"sparql\"}");

        assertEquals(400, response.statusCode());
        assertTrue(response.body(), response.body().contains("dataSources.dbpedia.sparqlEndpoint"));
        assertEquals("http://example.org/sparql", json(lookup.get("/api/config/dataSources/dbpedia")).get("sparqlEndpoint").asText());
    }

    @Test
    public void queryWithUnknownSourceIs400() throws Exception {
        lookup.put("/api/config/dataSources/dbpedia", SPARQL);

        HttpResponse<String> response = lookup.put("/api/config/fields/label", "{\"queries\":[{\"source\":\"nope\","
                + "\"query\":\"SELECT ?s ?l WHERE { ?s ?p ?l . #VALUES# }\"}]}");

        assertEquals(response.body(), 400, response.statusCode());
        assertTrue(response.body(), response.body().contains("label[0]") && response.body().contains("nope"));
    }

    @Test
    public void usedDataSourceCannotBeDeleted() throws Exception {
        lookup.put("/api/config/dataSources/dbpedia", SPARQL);
        lookup.put("/api/config/fields/label", "{\"queries\":[{\"source\":\"dbpedia\","
                + "\"query\":\"SELECT ?s ?l WHERE { ?s ?p ?l . #VALUES# }\"}]}");

        HttpResponse<String> response = lookup.delete("/api/config/dataSources/dbpedia");

        assertEquals(response.body(), 409, response.statusCode());
        assertTrue(response.body(), response.body().contains("used by label[0]"));
        assertFalse(response.body(), response.body().contains("unknown data source"));
        assertEquals(200, lookup.get("/api/config/dataSources/dbpedia").statusCode());
        assertEquals(204, lookup.delete("/api/config/fields/label").statusCode());
        assertEquals(204, lookup.delete("/api/config/dataSources/dbpedia").statusCode());
    }

    @Test
    public void secondSourceNeedsQueriesToNameTheirSource() throws Exception {
        lookup.put("/api/config/dataSources/dbpedia", SPARQL);
        lookup.put("/api/config/fields/label", "{\"queries\":[\"SELECT ?s ?l WHERE { ?s ?p ?l . #VALUES# }\"]}");

        HttpResponse<String> second = lookup.put("/api/config/dataSources/local", "{\"mode\":\"tdb\",\"tdbPath\":\"/data/tdb\"}");

        assertEquals(second.body(), 409, second.statusCode());
        assertTrue(second.body(), second.body().contains("label[0]"));
        assertEquals(404, lookup.get("/api/config/dataSources/local").statusCode());
    }

    @Test
    public void unknownFormatIs400() throws Exception {
        assertEquals(400, lookup.put("/api/config/search", "{\"format\":\"CSV\"}").statusCode());
    }

    @Test
    public void invalidBoostFormulaKeepsPrevious() throws Exception {
        String before = lookup.get("/api/config/search").body();

        assertEquals(400, lookup.put("/api/config/search", "{\"boostFormula\":\"1 +\"}").statusCode());
        assertEquals(before, lookup.get("/api/config/search").body());
    }

    @Test
    public void changeDataSourceOnlyLeavesSearch() throws Exception {
        lookup.put("/api/config/search", "{\"maxResults\":5}");
        String search = lookup.get("/api/config/search").body();

        HttpResponse<String> response = lookup.put("/api/config/dataSources/dbpedia",
                "{\"mode\":\"sparql\",\"sparqlEndpoint\":\"http://example.org/other\"}");

        assertEquals(201, response.statusCode());
        assertEquals(search, lookup.get("/api/config/search").body());
    }

    @Test
    public void omittedSearchValuesAreReset() throws Exception {
        lookup.put("/api/config/search", "{\"maxResults\":50}");

        lookup.put("/api/config/search", "{\"format\":\"JSON\"}");

        assertEquals(100, json(lookup.get("/api/config/search")).get("maxResults").asInt());
    }

    @Test
    public void yamlBodyIs415() throws Exception {
        HttpResponse<String> response = lookup.put("/api/config/search", "maxResults: 7\n", "application/yaml");

        assertEquals(response.body(), 415, response.statusCode());
        assertEquals(100, json(lookup.get("/api/config/search")).get("maxResults").asInt());
    }

    @Test
    public void unknownBlockIs404() throws Exception {
        assertEquals(404, lookup.get("/api/config/nope").statusCode());
        assertEquals(404, lookup.put("/api/config/nope", "{}").statusCode());
    }

    static final String WHOLE_JSON = "{\"dataSources\":{\"dbpedia\":" + SPARQL + "},"
            + "\"search\":{\"maxResults\":20},"
            + "\"fields\":{\"label\":{\"type\":\"text\",\"search\":{\"queryByDefault\":true},"
            + "\"queries\":[\"SELECT ?s ?l WHERE { ?s <http://www.w3.org/2000/01/rdf-schema#label> ?l . #VALUES# }\"]}}}";

    static final String WHOLE_YAML = String.join("\n",
            "dataSources:",
            "  dbpedia:",
            "    mode: sparql",
            "    sparqlEndpoint: http://example.org/sparql",
            "search:",
            "  maxResults: 20",
            "fields:",
            "  label:",
            "    type: text",
            "    search:",
            "      queryByDefault: true",
            "    queries:",
            "      - >",
            "        SELECT ?s ?l WHERE {",
            "          ?s <http://www.w3.org/2000/01/rdf-schema#label> ?l .",
            "          #VALUES#",
            "        }",
            "");

    @Test
    public void putWholeConfigurationAsJson() throws Exception {
        HttpResponse<String> response = lookup.put("/api/config", WHOLE_JSON);

        assertEquals(response.body(), 200, response.statusCode());
        assertTrue(response.headers().firstValue("ETag").isPresent());
        JsonNode stored = json(response).get("configuration");
        assertEquals("http://example.org/sparql", stored.get("dataSources").get("dbpedia").get("sparqlEndpoint").asText());
        assertEquals(20, stored.get("search").get("maxResults").asInt());
        assertEquals(List.of("label"), names(stored.get("fields")));
        assertTrue(json(response).get("warnings").isArray());

        HttpResponse<String> read = lookup.get("/api/config");
        assertEquals(stored, json(read));
        assertEquals(response.headers().firstValue("ETag"), read.headers().firstValue("ETag"));
        ConfigFile file = ConfigFile.read(lookup.configFile().toString());
        assertEquals(List.of("label"), file.getConfiguration().fieldNames());
    }

    @Test
    public void putWholeConfigurationAsYaml() throws Exception {
        for (String contentType : List.of("application/yaml", "application/x-yaml", "text/yaml; charset=utf-8")) {
            lookup.put("/api/config", "{}");
            HttpResponse<String> response = lookup.put("/api/config", WHOLE_YAML, contentType);

            assertEquals(contentType + ": " + response.body(), 200, response.statusCode());
            JsonNode read = json(lookup.get("/api/config"));
            assertEquals(List.of("dbpedia"), names(read.get("dataSources")));
            assertEquals(20, read.get("search").get("maxResults").asInt());
            assertTrue(read.get("fields").get("label").get("queries").get(0).get("query").asText().contains("#VALUES#"));
        }
    }

    @Test
    public void putWholeConfigurationReplacesEverything() throws Exception {
        lookup.put("/api/config", WHOLE_JSON);

        HttpResponse<String> response = lookup.put("/api/config", "fields:\n  title: {}\n", "application/yaml");

        assertEquals(response.body(), 200, response.statusCode());
        JsonNode read = json(lookup.get("/api/config"));
        assertEquals(List.of(), names(read.get("dataSources")));
        assertEquals("omitted search settings are reset to their defaults", 100, read.get("search").get("maxResults").asInt());
        assertEquals(List.of("title"), names(read.get("fields")));
    }

    @Test
    public void invalidWholeConfigurationIs400AndKeepsTheOldOne() throws Exception {
        lookup.put("/api/config", WHOLE_JSON);
        JsonNode before = json(lookup.get("/api/config"));

        HttpResponse<String> unknownSource = lookup.put("/api/config",
                "{\"fields\":{\"label\":{\"queries\":[{\"source\":\"nope\",\"query\":\"SELECT ?s ?l WHERE { ?s ?p ?l . #VALUES# }\"}]}}}");
        HttpResponse<String> unknownKey = lookup.put("/api/config", "lookupFields: []\n", "application/yaml");
        HttpResponse<String> notAMap = lookup.put("/api/config", "- a\n- b\n", "application/yaml");
        HttpResponse<String> badYaml = lookup.put("/api/config", "fields: [\n", "application/yaml");
        HttpResponse<String> empty = lookup.put("/api/config", "", "application/yaml");

        for (HttpResponse<String> response : List.of(unknownSource, unknownKey, notAMap, badYaml, empty)) {
            assertEquals(response.body(), 400, response.statusCode());
            assertTrue(response.body(), json(response).get("errors").size() > 0);
        }
        assertEquals(before, json(lookup.get("/api/config")));
    }

    @Test
    public void putWholeConfigurationOtherContentTypeIs415() throws Exception {
        HttpResponse<String> response = lookup.put("/api/config", "fields: {}", "text/plain");

        assertEquals(response.body(), 415, response.statusCode());
        assertTrue(response.body(), response.body().contains("YAML"));
    }

    @Test
    public void putWholeConfigurationChecksIfMatch() throws Exception {
        String etag = lookup.get("/api/config").headers().firstValue("ETag").get();
        lookup.put("/api/config/search", "{\"maxResults\":5}");

        assertEquals(412, lookup.putIfMatch("/api/config", WHOLE_JSON, etag).statusCode());
        assertEquals(5, json(lookup.get("/api/config/search")).get("maxResults").asInt());

        String current = lookup.get("/api/config").headers().firstValue("ETag").get();
        assertEquals(200, lookup.putIfMatch("/api/config", WHOLE_JSON, current).statusCode());
    }
}
