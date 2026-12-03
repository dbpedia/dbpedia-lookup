package org.dbpedia.lookup.server;

import static org.dbpedia.lookup.server.TestLookup.json;
import static org.junit.Assert.assertEquals;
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

    @Test
    public void wholeConfiguration() throws Exception {
        HttpResponse<String> response = lookup.get("/api/config");
        JsonNode settings = json(response);

        assertEquals(200, response.statusCode());
        assertTrue(response.headers().firstValue("ETag").isPresent());
        List<String> keys = new ArrayList<>();
        settings.fieldNames().forEachRemaining(keys::add);
        assertEquals(List.of("dataSource", "search", "fields"), keys);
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
        HttpResponse<String> response = lookup.put("/api/config/dataSource", SPARQL);

        assertEquals(200, response.statusCode());
        HttpResponse<String> read = lookup.get("/api/config/dataSource");
        assertEquals(200, read.statusCode());
        assertTrue(read.headers().firstValue("ETag").isPresent());
        assertEquals("http://example.org/sparql", json(read).get("sparqlEndpoint").asText());
    }

    @Test
    public void noDataSourceIs404() throws Exception {
        assertEquals(404, lookup.get("/api/config/dataSource").statusCode());
    }

    @Test
    public void missingValueForModeKeepsPrevious() throws Exception {
        lookup.put("/api/config/dataSource", SPARQL);

        HttpResponse<String> response = lookup.put("/api/config/dataSource", "{\"mode\":\"sparql\"}");

        assertEquals(400, response.statusCode());
        assertEquals("http://example.org/sparql", json(lookup.get("/api/config/dataSource")).get("sparqlEndpoint").asText());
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

        HttpResponse<String> response = lookup.put("/api/config/dataSource",
                "{\"mode\":\"sparql\",\"sparqlEndpoint\":\"http://example.org/other\"}");

        assertEquals(200, response.statusCode());
        assertEquals(search, lookup.get("/api/config/search").body());
    }

    @Test
    public void omittedSearchValuesAreReset() throws Exception {
        lookup.put("/api/config/search", "{\"maxResults\":50}");

        lookup.put("/api/config/search", "{\"format\":\"JSON\"}");

        assertEquals(100, json(lookup.get("/api/config/search")).get("maxResults").asInt());
    }

    @Test
    public void indexPathIsIgnoredWithWarning() throws Exception {
        HttpResponse<String> response = lookup.put("/api/config/dataSource",
                "{\"mode\":\"sparql\",\"sparqlEndpoint\":\"http://example.org/sparql\",\"indexPath\":\"/elsewhere\"}");

        assertEquals(200, response.statusCode());
        assertTrue(response.body(), json(response).get("warnings").toString().contains("indexPath"));
        assertTrue(lookup.server.getIndex().getPath().toString().contains("lookup-index"));
    }

    @Test
    public void yamlBody() throws Exception {
        HttpResponse<String> response = lookup.put("/api/config/search", "maxResults: 7\n", "application/yaml");

        assertEquals(response.body(), 200, response.statusCode());
        assertEquals(7, json(lookup.get("/api/config/search")).get("maxResults").asInt());
    }

    @Test
    public void rootPutIs405AndUnknownBlockIs404() throws Exception {
        HttpResponse<String> put = lookup.put("/api/config", "{}");
        assertEquals(405, put.statusCode());
        assertTrue(put.body(), put.body().contains("/api/config/dataSource") && put.body().contains("/api/config/fields"));
        assertEquals(404, lookup.get("/api/config/nope").statusCode());
        assertEquals(404, lookup.put("/api/config/nope", "{}").statusCode());
    }
}
