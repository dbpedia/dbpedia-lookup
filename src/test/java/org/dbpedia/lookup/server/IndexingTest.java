package org.dbpedia.lookup.server;

import static org.dbpedia.lookup.server.TestLookup.first;
import static org.dbpedia.lookup.server.TestLookup.ids;
import static org.dbpedia.lookup.server.TestLookup.json;
import static org.dbpedia.lookup.server.TestLookup.values;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.dbpedia.lookup.config.Json;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import com.fasterxml.jackson.databind.JsonNode;

/** Scenarios of the indexing spec, against a Lookup with an in-memory data source. */
public class IndexingTest {

    static final String PREFIXES = "@prefix ex: <http://example.org/> .\n"
            + "@prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .\n";

    static final String DATA = PREFIXES
            + "ex:a rdfs:label \"Alpha\" , \"Aleph\" ; ex:population 100 ; ex:type \"City\" .\n"
            + "ex:b rdfs:label \"Beta\" ; ex:population 2000 ; ex:type \"Town\" .\n"
            + "ex:c rdfs:label \"Gamma\" ; ex:population 30000 ; ex:type \"City\" .\n";

    static final String ID_FIELD = "{\"name\":\"id\",\"type\":\"string\",\"search\":{\"queryByDefault\":false}}";

    static final String LABEL_FIELD = "{\"name\":\"label\",\"type\":\"text\",\"search\":{\"queryByDefault\":true},"
            + "\"queries\":[\"SELECT ?thing ?name WHERE { ?thing <http://www.w3.org/2000/01/rdf-schema#label> ?name . #VALUES# }\"]}";

    static final String POPULATION_FIELD = "{\"name\":\"population\",\"type\":\"numeric\","
            + "\"queries\":[\"SELECT ?s ?p WHERE { ?s <http://example.org/population> ?p . #VALUES# }\"]}";

    static final String TYPE_FIELD_UNRESTRICTED = "{\"name\":\"type\",\"type\":\"string\","
            + "\"queries\":[\"SELECT ?s ?t WHERE { ?s <http://example.org/type> ?t }\"]}";

    static final String A = "http://example.org/a";

    private TestLookup lookup;

    private Path data;

    @Before
    public void setUp() throws Exception {
        lookup = TestLookup.start();
        data = TestLookup.turtle(DATA);
        lookup.memoryDataSource(data);
        lookup.createField(ID_FIELD);
        lookup.createField(LABEL_FIELD);
        lookup.createField(POPULATION_FIELD);
    }

    @After
    public void tearDown() throws Exception {
        lookup.close();
    }

    private void data(String turtle) throws Exception {
        Files.writeString(data, turtle);
    }

    private JsonNode run(String... pairs) throws Exception {
        HttpResponse<String> response = lookup.form("/api/index/run", pairs);
        assertEquals(response.body(), 200, response.statusCode());
        return json(response);
    }

    private JsonNode rebuild() throws Exception {
        HttpResponse<String> response = lookup.form("/api/index/rebuild");
        assertEquals(response.body(), 200, response.statusCode());
        return json(response);
    }

    private static Set<String> set(List<String> list) {
        return new TreeSet<>(list);
    }

    @Test
    public void rebuildIndexesAllDocumentsWithFreeVariableNames() throws Exception {
        JsonNode report = rebuild();

        assertEquals("success", report.get("status").asText());
        assertEquals(3, report.get("documents").get("written").asInt());
        assertEquals(Set.of("Alpha", "Aleph"), set(values(lookup.document(A), "label")));
        assertEquals("100", first(lookup.document(A), "population"));
    }

    @Test
    public void runAllFieldsForOneDocument() throws Exception {
        JsonNode report = run("values", A);

        assertEquals("success", report.get("status").asText());
        assertNotNull(lookup.document(A));
        assertNull("only the named document is indexed", lookup.document("http://example.org/b"));
    }

    @Test
    public void runParametersAsMultipartAndQueryString() throws Exception {
        HttpResponse<String> multipart = lookup.multipart("/api/index/run", "values", A + ",http://example.org/b");
        assertEquals(multipart.body(), 200, multipart.statusCode());
        assertNotNull(lookup.document("http://example.org/b"));

        HttpResponse<String> query = lookup.post("/api/index/run?values=http://example.org/c&fields=label", "");
        assertEquals(query.body(), 200, query.statusCode());
        assertNotNull(lookup.document("http://example.org/c"));
    }

    @Test
    public void oldConfigFieldIsRejected() throws Exception {
        HttpResponse<String> response = lookup.multipart("/api/index/run", "config", "indexMode: INDEX_SPARQL_ENDPOINT",
                "values", A);

        assertEquals(400, response.statusCode());
        assertTrue(response.body(), response.body().contains("/api/config/fields"));
    }

    @Test
    public void unknownFieldIsRejectedAndNothingIndexed() throws Exception {
        HttpResponse<String> response = lookup.form("/api/index/run", "fields", "label,nope");

        assertEquals(400, response.statusCode());
        assertTrue(response.body(), response.body().contains("nope"));
        assertTrue(ids(lookup.search("query", "Alpha")).isEmpty());
    }

    @Test
    public void invalidValueIsRejected() throws Exception {
        HttpResponse<String> response = lookup.form("/api/index/run", "values", "not a uri");

        assertEquals(400, response.statusCode());
    }

    @Test
    public void removedValueDisappears() throws Exception {
        rebuild();
        data(DATA.replace("\"Alpha\" , \"Aleph\"", "\"Alpha\""));

        run("values", A);

        assertEquals(List.of("Alpha"), values(lookup.document(A), "label"));
    }

    @Test
    public void documentWithoutResultsDisappears() throws Exception {
        rebuild();
        data(PREFIXES + "ex:b rdfs:label \"Beta\" .\n");

        JsonNode report = run("values", A);

        assertNull(lookup.document(A));
        assertEquals(1, report.get("documents").get("deleted").asInt());
        assertNotNull("other documents stay", lookup.document("http://example.org/b"));
    }

    @Test
    public void onlyNamedFieldsAreReplaced() throws Exception {
        rebuild();
        data(PREFIXES + "ex:a rdfs:label \"Omega\" .\n");

        run("values", A, "fields", "label");

        JsonNode doc = lookup.document(A);
        assertEquals(List.of("Omega"), values(doc, "label"));
        assertEquals("population is unchanged", "100", first(doc, "population"));
    }

    @Test
    public void refillOneFieldEverywhere() throws Exception {
        rebuild();
        data(DATA.replace("\"Beta\"", "\"Bravo\"").replace("ex:population 100", "ex:population 1"));

        run("fields", "label");

        assertEquals(List.of("Bravo"), values(lookup.document("http://example.org/b"), "label"));
        assertEquals("other fields are unchanged", "100", first(lookup.document(A), "population"));
    }

    @Test
    public void namedFieldWithoutPlaceholderIsRejectedWithValues() throws Exception {
        lookup.createField(TYPE_FIELD_UNRESTRICTED);

        HttpResponse<String> response = lookup.form("/api/index/run", "values", A, "fields", "type");

        assertEquals(400, response.statusCode());
        assertTrue(response.body(), response.body().contains("type[0]"));
    }

    @Test
    public void unnamedFieldWithoutPlaceholderIsSkippedAndKept() throws Exception {
        lookup.createField(TYPE_FIELD_UNRESTRICTED);
        rebuild();
        assertEquals("City", first(lookup.document(A), "type"));
        data(DATA.replace("\"Alpha\" , \"Aleph\"", "\"Alpha\"").replace("ex:type \"City\" ;", "").replace(
                "ex:a rdfs:label \"Alpha\" ; ex:population 100 ; ex:type \"City\" .",
                "ex:a rdfs:label \"Alpha\" ; ex:population 100 ."));

        JsonNode report = run("values", A);

        JsonNode doc = lookup.document(A);
        assertEquals("type is kept", "City", first(doc, "type"));
        assertEquals(List.of("Alpha"), values(doc, "label"));
        assertTrue(report.get("warnings").toString(), report.get("warnings").toString().contains("type[0]"));
        JsonNode typeReport = report.get("fields").get(3);
        assertEquals("type", typeReport.get("name").asText());
        assertTrue(typeReport.get("queries").get(0).get("skipped").asBoolean());
    }

    @Test
    public void fieldWithoutQueriesKeepsItsValuesUnlessNamed() throws Exception {
        rebuild();
        assertEquals(200, lookup.put("/api/config/fields/population", "{\"type\":\"numeric\"}").statusCode());

        run("values", A);
        assertEquals("not named: kept", "100", first(lookup.document(A), "population"));

        run("values", A, "fields", "population");
        assertNull("named: emptied", first(lookup.document(A), "population"));
    }

    @Test
    public void numericFieldKeepsRangeSearchAfterPartialReindex() throws Exception {
        rebuild();
        data(PREFIXES + "ex:a rdfs:label \"Alpha new\" ; ex:population 100 .\n");

        run("values", A, "fields", "label");

        // A numeric field restored from stored values still sorts and filters as a number
        HttpResponse<String> response = lookup.get("/api/search?query=Alpha&populationType=numeric");
        assertEquals(response.body(), 200, response.statusCode());
        JsonNode doc = lookup.document(A);
        assertEquals("100", first(doc, "population"));
        assertEquals(List.of("Alpha new"), values(doc, "label"));
    }

    @Test
    public void rebuildAfterTypeChange() throws Exception {
        rebuild();
        assertEquals("a text label matches a single word", List.of(A), ids(lookup.search("label", "Aleph")));

        HttpResponse<String> update = lookup.putField(LABEL_FIELD.replace("\"type\":\"text\"", "\"type\":\"string\""));
        assertEquals(update.body(), 200, update.statusCode());
        data(PREFIXES + "ex:a rdfs:label \"Alpha Centauri\" .\n");

        rebuild();

        assertTrue("a string label is one term", ids(lookup.search("label", "Centauri", "labelExact", "true", "labelTokenize", "false")).isEmpty());
        assertEquals(List.of(A), ids(lookup.search("label", "Alpha Centauri", "labelExact", "true", "labelTokenize", "false")));
    }

    @Test
    public void runWithoutDataSourceIs409() throws Exception {
        try (TestLookup fresh = TestLookup.start()) {
            fresh.createField(LABEL_FIELD);

            HttpResponse<String> response = fresh.form("/api/index/run", "values", A);

            assertEquals(409, response.statusCode());
            assertTrue(response.body(), response.body().contains("no data source"));
        }
    }

    @Test
    public void deleteRemovesOneDocument() throws Exception {
        rebuild();

        HttpResponse<String> response = lookup.form("/api/index/delete", "values", A);

        assertEquals(response.body(), 200, response.statusCode());
        assertEquals(1, json(response).get("documents").get("deleted").asInt());
        assertNull(lookup.document(A));
        assertNotNull(lookup.document("http://example.org/b"));
    }

    @Test
    public void deleteWithoutValuesIs400() throws Exception {
        assertEquals(400, lookup.form("/api/index/delete").statusCode());
    }

    @Test
    public void clearKeepsTheConfiguration() throws Exception {
        rebuild();
        String fields = lookup.get("/api/config/fields").body();

        HttpResponse<String> response = lookup.form("/api/index/clear");

        assertEquals(200, response.statusCode());
        assertEquals(3, json(response).get("documents").get("deleted").asInt());
        assertTrue(ids(lookup.search("query", "Alpha")).isEmpty());
        assertEquals(fields, lookup.get("/api/config/fields").body());
    }

    @Test
    public void searchSeesTheRunImmediately() throws Exception {
        run("values", A);

        assertEquals(List.of(A), ids(lookup.search("query", "Alpha")));
    }

    @Test
    public void unknownOperationIs404AndGetIs405() throws Exception {
        assertEquals(404, lookup.form("/api/index/nope").statusCode());
        assertEquals(405, lookup.get("/api/index/run").statusCode());
    }

    @Test
    public void twoRunsAtOnceBothSucceed() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<HttpResponse<String>> first = pool.submit(() -> lookup.form("/api/index/rebuild"));
            Future<HttpResponse<String>> second = pool.submit(() -> lookup.form("/api/index/run", "values", A));
            assertEquals(200, first.get().statusCode());
            assertEquals(200, second.get().statusCode());
        } finally {
            pool.shutdown();
        }
        assertNotNull(lookup.document(A));
        assertNotNull(lookup.document("http://example.org/c"));
    }

    @Test
    public void fieldChangeDuringRunUsesTheOldQueries() throws Exception {
        try (StubSparqlEndpoint endpoint = new StubSparqlEndpoint(DATA)) {
            lookup.put("/api/config/dataSources/" + TestLookup.SOURCE, "{\"mode\":\"sparql\",\"sparqlEndpoint\":\"" + endpoint.url() + "\"}");
            CompletableFuture<HttpResponse<String>> running = CompletableFuture.supplyAsync(() -> {
                try {
                    return lookup.form("/api/index/run", "values", A);
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });
            // Change the field once the run is talking to the endpoint
            long deadline = System.currentTimeMillis() + 10_000;
            while (endpoint.queries.isEmpty() && System.currentTimeMillis() < deadline) {
                Thread.sleep(5);
            }
            lookup.putField(LABEL_FIELD.replace("rdf-schema#label", "rdf-schema#comment"));
            assertEquals(200, running.get().statusCode());
            assertTrue(endpoint.queries.stream().anyMatch(q -> q.contains("rdf-schema#label")));

            endpoint.queries.clear();
            run("values", A);
            assertTrue("the next run uses the new query",
                    endpoint.queries.stream().anyMatch(q -> q.contains("rdf-schema#comment")));
        }
    }

    @Test
    public void reportForOneFailingQuery() throws Exception {
        try (StubSparqlEndpoint endpoint = new StubSparqlEndpoint(DATA)) {
            lookup.put("/api/config/dataSources/" + TestLookup.SOURCE, "{\"mode\":\"sparql\",\"sparqlEndpoint\":\"" + endpoint.url() + "\"}");
            lookup.put("/api/config/fields/label", "{\"type\":\"text\",\"search\":{\"queryByDefault\":true},\"queries\":["
                    + "\"SELECT ?s ?l WHERE { ?s <http://www.w3.org/2000/01/rdf-schema#label> ?l . #VALUES# }\","
                    + "\"SELECT ?s ?l WHERE { ?s <http://example.org/FAIL> ?l . #VALUES# }\"]}");

            JsonNode report = rebuild();

            assertEquals("partial", report.get("status").asText());
            JsonNode label = report.get("fields").get(1);
            assertEquals("label", label.get("name").asText());
            assertEquals(4, label.get("queries").get(0).get("bindings").asInt());
            assertFalse(label.get("queries").get(0).has("error"));
            assertTrue(label.get("queries").get(1).get("error").asText().length() > 0);
            assertEquals("the other queries are indexed", "100", first(lookup.document(A), "population"));
        }
    }

    @Test
    public void reportForSuccessfulRunListsEveryQuery() throws Exception {
        JsonNode report = rebuild();

        assertEquals("success", report.get("status").asText());
        assertEquals(3, report.get("fields").size());
        JsonNode label = report.get("fields").get(1).get("queries").get(0);
        assertEquals(0, label.get("query").asInt());
        assertEquals(4, label.get("bindings").asInt());
        assertTrue(label.has("durationMs"));
        assertNotNull(Json.writeJson(report));
    }

    @Test
    public void twoDataSourcesFillTheSameDocuments() throws Exception {
        try (TestLookup two = TestLookup.start()) {
            Path labels = TestLookup.turtle(PREFIXES + "ex:a rdfs:label \"Alpha\" .\nex:b rdfs:label \"Beta\" .\n");
            Path codes = TestLookup.turtle(PREFIXES + "ex:a ex:code \"A-1\" .\nex:c ex:code \"C-3\" .\n");
            two.put("/api/config/dataSources/labels", "{\"mode\":\"memory\",\"dataPath\":" + Json.writeJson(labels.toString()) + "}");
            two.put("/api/config/dataSources/codes", "{\"mode\":\"memory\",\"dataPath\":" + Json.writeJson(codes.toString()) + "}");
            two.createField(ID_FIELD);
            // label as full text from one source, code as one exact term from the other
            two.createField("{\"name\":\"label\",\"type\":\"text\",\"search\":{\"queryByDefault\":true},\"queries\":["
                    + "{\"source\":\"labels\",\"query\":\"SELECT ?s ?l WHERE { ?s <http://www.w3.org/2000/01/rdf-schema#label> ?l . #VALUES# }\"}]}");
            two.createField("{\"name\":\"code\",\"type\":\"string\",\"search\":{\"queryByDefault\":true},\"queries\":["
                    + "{\"source\":\"codes\",\"query\":\"SELECT ?s ?c WHERE { ?s <http://example.org/code> ?c . #VALUES# }\"}]}");

            HttpResponse<String> response = two.form("/api/index/rebuild");
            assertEquals(response.body(), 200, response.statusCode());
            JsonNode report = json(response);

            assertEquals("labels", sourceOf(report, "label"));
            assertEquals("codes", sourceOf(report, "code"));
            JsonNode a = two.document(A);
            assertEquals("Alpha", first(a, "label"));
            assertEquals("A-1", first(a, "code"));
            assertEquals(List.of("http://example.org/b"), ids(two.search("query", "Beta")));
            assertEquals(List.of("http://example.org/c"), ids(two.search("code", "C-3", "codeExact", "true", "codeTokenize", "false")));
        }
    }

    private static String sourceOf(JsonNode report, String field) {
        for (JsonNode fieldReport : report.get("fields")) {
            if (field.equals(fieldReport.get("name").asText())) {
                return fieldReport.get("queries").get(0).get("source").asText();
            }
        }
        return null;
    }
}
