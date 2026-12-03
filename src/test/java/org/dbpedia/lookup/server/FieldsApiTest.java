package org.dbpedia.lookup.server;

import static org.dbpedia.lookup.server.TestLookup.json;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.net.http.HttpResponse;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import com.fasterxml.jackson.databind.JsonNode;

/** Scenarios of the field-configuration spec over HTTP. */
public class FieldsApiTest {

    static final String LABEL = "{\"name\":\"label\",\"type\":\"text\",\"search\":{\"weight\":10,\"queryByDefault\":true,"
            + "\"highlight\":true},\"queries\":[\"SELECT ?s ?l WHERE { ?s <http://www.w3.org/2000/01/rdf-schema#label> ?l . #VALUES# }\"]}";

    static final String COMMENT = "{\"name\":\"comment\",\"queries\":[\"SELECT ?s ?c WHERE { ?s <http://www.w3.org/2000/01/rdf-schema#comment> ?c . #VALUES# }\"]}";

    private TestLookup lookup;

    @Before
    public void setUp() throws Exception {
        lookup = TestLookup.start();
        lookup.createField(LABEL);
    }

    @After
    public void tearDown() throws Exception {
        lookup.close();
    }

    @Test
    public void completeFieldIsReturnedUnchanged() throws Exception {
        JsonNode field = json(lookup.get("/api/config/fields/label"));

        assertEquals("label", field.get("name").asText());
        assertEquals("text", field.get("type").asText());
        assertEquals(10, field.get("search").get("weight").asInt());
        assertTrue(field.get("search").get("highlight").asBoolean());
        assertEquals(1, field.get("queries").size());
    }

    @Test
    public void omittedSearchValuesTakeDefaults() throws Exception {
        lookup.createField("{\"name\":\"plain\"}");

        JsonNode search = json(lookup.get("/api/config/fields/plain")).get("search");

        assertTrue(search.get("tokenize").asBoolean());
        assertFalse(search.get("exact").asBoolean());
        assertFalse(search.get("required").asBoolean());
        assertFalse(search.get("queryByDefault").asBoolean());
        assertEquals(1.0, search.get("weight").asDouble(), 0);
        assertEquals(0, search.get("aliases").size());
    }

    @Test
    public void unknownTypeIsRejected() throws Exception {
        HttpResponse<String> response = lookup.post("/api/config/fields", "{\"name\":\"x\",\"type\":\"fulltext\"}");

        assertEquals(400, response.statusCode());
        assertTrue(response.body(), response.body().contains("x") && response.body().contains("fulltext"));
    }

    @Test
    public void wildcardAndWrongVariableCountAreRejectedWithPosition() throws Exception {
        HttpResponse<String> wildcard = lookup.post("/api/config/fields",
                "{\"name\":\"x\",\"queries\":[\"SELECT * WHERE { ?s ?p ?o }\"]}");
        assertEquals(400, wildcard.statusCode());

        HttpResponse<String> three = lookup.post("/api/config/fields", "{\"name\":\"x\",\"queries\":["
                + "\"SELECT ?s ?o WHERE { ?s ?p ?o . #VALUES# }\",\"SELECT ?s ?p ?o WHERE { ?s ?p ?o }\"]}");
        assertEquals(400, three.statusCode());
        assertTrue(three.body(), three.body().contains("x[1]"));
    }

    @Test
    public void syntaxErrorAndNonSelectAreRejected() throws Exception {
        assertEquals(400, lookup.post("/api/config/fields", "{\"name\":\"x\",\"queries\":[\"SELECT ?s ?o WHERE { ?s ?p \"]}").statusCode());
        assertEquals(400, lookup.post("/api/config/fields", "{\"name\":\"x\",\"queries\":[\"ASK { ?s ?p ?o }\"]}").statusCode());
    }

    @Test
    public void missingPlaceholderGivesWarning() throws Exception {
        HttpResponse<String> response = lookup.post("/api/config/fields",
                "{\"name\":\"type\",\"queries\":[\"SELECT ?s ?t WHERE { ?s a ?t }\"]}");

        assertEquals(201, response.statusCode());
        assertTrue(response.body(), json(response).get("warnings").toString().contains("type[0]"));
    }

    @Test
    public void readAllFieldsWithETag() throws Exception {
        HttpResponse<String> response = lookup.get("/api/config/fields");

        assertEquals(200, response.statusCode());
        assertTrue(json(response).isArray());
        assertEquals(1, json(response).size());
        assertTrue(response.headers().firstValue("ETag").isPresent());
    }

    @Test
    public void unknownFieldIs404() throws Exception {
        assertEquals(404, lookup.get("/api/config/fields/nope").statusCode());
    }

    @Test
    public void stableETag() throws Exception {
        String one = lookup.get("/api/config/fields/label").headers().firstValue("ETag").get();
        String all = lookup.get("/api/config/fields").headers().firstValue("ETag").get();

        HttpResponse<String> update = lookup.put("/api/config/fields/label", lookup.get("/api/config/fields/label").body());
        assertEquals(200, update.statusCode());

        assertEquals(one, lookup.get("/api/config/fields/label").headers().firstValue("ETag").get());
        assertEquals(all, lookup.get("/api/config/fields").headers().firstValue("ETag").get());
    }

    @Test
    public void createField() throws Exception {
        HttpResponse<String> response = lookup.post("/api/config/fields", COMMENT);

        assertEquals(201, response.statusCode());
        assertEquals("/api/config/fields/comment", response.headers().firstValue("Location").get());
        assertEquals(200, lookup.get("/api/config/fields/comment").statusCode());
    }

    @Test
    public void createFieldFromYaml() throws Exception {
        HttpResponse<String> response = lookup.send(lookup.builder("/api/config/fields", "Content-Type", "application/yaml")
                .POST(java.net.http.HttpRequest.BodyPublishers.ofString("name: note\ntype: string\n")).build());

        assertEquals(response.body(), 201, response.statusCode());
        assertEquals("string", json(lookup.get("/api/config/fields/note")).get("type").asText());
    }

    @Test
    public void existingFieldIs409AndUnchanged() throws Exception {
        String before = lookup.get("/api/config/fields/label").body();

        HttpResponse<String> response = lookup.post("/api/config/fields", "{\"name\":\"label\",\"type\":\"string\"}");

        assertEquals(409, response.statusCode());
        assertEquals(before, lookup.get("/api/config/fields/label").body());
    }

    @Test
    public void missingNameIs400() throws Exception {
        assertEquals(400, lookup.post("/api/config/fields", "{\"type\":\"text\"}").statusCode());
    }

    @Test
    public void jsonEscapesAreAccepted() throws Exception {
        HttpResponse<String> response = lookup.post("/api/config/fields",
                "{\"name\":\"slash\",\"queries\":[\"SELECT ?s ?l WHERE { ?s <http:\\/\\/example.org\\/p> ?l . #VALUES# }\"]}");

        assertEquals(response.body(), 201, response.statusCode());
        assertTrue(json(lookup.get("/api/config/fields/slash")).get("queries").get(0).asText().contains("<http://example.org/p>"));
    }

    @Test
    public void unknownPropertyIs400() throws Exception {
        assertEquals(400, lookup.post("/api/config/fields", "{\"name\":\"x\",\"wieght\":2}").statusCode());
    }

    @Test
    public void invalidJsonIs400() throws Exception {
        assertEquals(400, lookup.post("/api/config/fields", "{nope").statusCode());
    }

    @Test
    public void updateField() throws Exception {
        HttpResponse<String> response = lookup.put("/api/config/fields/label", LABEL.replace("\"weight\":10", "\"weight\":3"));

        assertEquals(200, response.statusCode());
        assertEquals(3, json(lookup.get("/api/config/fields/label")).get("search").get("weight").asInt());
    }

    @Test
    public void omittedValuesAreReset() throws Exception {
        lookup.put("/api/config/fields/label", LABEL.replace(",\"highlight\":true", ""));

        assertFalse(json(lookup.get("/api/config/fields/label")).get("search").get("highlight").asBoolean());
    }

    @Test
    public void updateUnknownFieldIs404AndCreatesNothing() throws Exception {
        assertEquals(404, lookup.put("/api/config/fields/nope", "{\"type\":\"text\"}").statusCode());
        assertEquals(404, lookup.get("/api/config/fields/nope").statusCode());
    }

    @Test
    public void renameAttemptIs400() throws Exception {
        String before = lookup.get("/api/config/fields/label").body();

        assertEquals(400, lookup.put("/api/config/fields/label", "{\"name\":\"title\"}").statusCode());
        assertEquals(before, lookup.get("/api/config/fields/label").body());
    }

    @Test
    public void invalidUpdateKeepsPreviousDefinition() throws Exception {
        String before = lookup.get("/api/config/fields/label").body();

        HttpResponse<String> response = lookup.put("/api/config/fields/label",
                "{\"queries\":[\"SELECT ?s ?p ?o WHERE { ?s ?p ?o }\"]}");

        assertEquals(400, response.statusCode());
        assertEquals(before, lookup.get("/api/config/fields/label").body());
    }

    @Test
    public void deleteField() throws Exception {
        lookup.createField(COMMENT);

        assertEquals(204, lookup.delete("/api/config/fields/comment").statusCode());
        assertEquals(404, lookup.get("/api/config/fields/comment").statusCode());
    }

    @Test
    public void deleteUnknownFieldIs404() throws Exception {
        assertEquals(404, lookup.delete("/api/config/fields/nope").statusCode());
    }

    @Test
    public void unsupportedMethodsAre405() throws Exception {
        assertEquals(405, lookup.put("/api/config/fields", "[]").statusCode());
        assertEquals(405, lookup.delete("/api/config/fields").statusCode());
        assertEquals(405, lookup.post("/api/config/fields/label", LABEL).statusCode());
    }

    @Test
    public void corsPreflightAllowsPutAndDelete() throws Exception {
        HttpResponse<String> response = lookup.send(lookup.builder("/api/config/fields/label",
                "Origin", "http://example.org", "Access-Control-Request-Method", "PUT")
                .method("OPTIONS", java.net.http.HttpRequest.BodyPublishers.noBody()).build());

        String allowed = response.headers().firstValue("Access-Control-Allow-Methods").orElse("");
        assertNotNull(allowed);
        assertTrue(allowed, allowed.contains("PUT") && allowed.contains("DELETE"));
    }

    @Test
    public void ifMatchPreventsLostUpdates() throws Exception {
        String etag = lookup.get("/api/config/fields/label").headers().firstValue("ETag").orElseThrow();
        String first = LABEL.replace("\"weight\":10", "\"weight\":3");
        String second = LABEL.replace("\"weight\":10", "\"weight\":5");

        // Both clients read the same version; the first write wins, the second gets 412
        assertEquals(200, lookup.putIfMatch("/api/config/fields/label", first, etag).statusCode());
        HttpResponse<String> stale = lookup.putIfMatch("/api/config/fields/label", second, etag);

        assertEquals(stale.body(), 412, stale.statusCode());
        assertEquals(3, json(lookup.get("/api/config/fields/label")).get("search").get("weight").asInt());
    }

    @Test
    public void ifMatchWithTheCurrentETagOrStarSucceeds() throws Exception {
        HttpResponse<String> read = lookup.get("/api/config/fields/label");
        String etag = read.headers().firstValue("ETag").orElseThrow();

        HttpResponse<String> updated = lookup.putIfMatch("/api/config/fields/label", LABEL, etag);
        assertEquals(200, updated.statusCode());
        assertEquals(200, lookup.putIfMatch("/api/config/fields/label", LABEL, "*").statusCode());
        assertEquals(412, lookup.putIfMatch("/api/config/dataSource", ConfigApiTest.SPARQL, "*").statusCode());
    }
}
