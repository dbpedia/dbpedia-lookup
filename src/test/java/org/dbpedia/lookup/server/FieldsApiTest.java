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

/** Scenarios of the field-configuration spec over HTTP: fields by name below /api/config/fields. */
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

        assertFalse("the name is the key, not part of the field", field.has("name"));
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
        HttpResponse<String> response = lookup.put("/api/config/fields/x", "{\"type\":\"fulltext\"}");

        assertEquals(400, response.statusCode());
        assertTrue(response.body(), response.body().contains("x") && response.body().contains("fulltext"));
    }

    @Test
    public void wildcardAndWrongVariableCountAreRejectedWithPosition() throws Exception {
        HttpResponse<String> wildcard = lookup.put("/api/config/fields/x",
                "{\"queries\":[\"SELECT * WHERE { ?s ?p ?o }\"]}");
        assertEquals(400, wildcard.statusCode());

        HttpResponse<String> three = lookup.put("/api/config/fields/x", "{\"queries\":["
                + "\"SELECT ?s ?o WHERE { ?s ?p ?o . #VALUES# }\",\"SELECT ?s ?p ?o WHERE { ?s ?p ?o }\"]}");
        assertEquals(400, three.statusCode());
        assertTrue(three.body(), three.body().contains("x[1]"));
    }

    @Test
    public void syntaxErrorAndNonSelectAreRejected() throws Exception {
        assertEquals(400, lookup.put("/api/config/fields/x", "{\"queries\":[\"SELECT ?s ?o WHERE { ?s ?p \"]}").statusCode());
        assertEquals(400, lookup.put("/api/config/fields/x", "{\"queries\":[\"ASK { ?s ?p ?o }\"]}").statusCode());
    }

    @Test
    public void missingPlaceholderGivesWarning() throws Exception {
        HttpResponse<String> response = lookup.put("/api/config/fields/type",
                "{\"queries\":[\"SELECT ?s ?t WHERE { ?s a ?t }\"]}");

        assertEquals(201, response.statusCode());
        assertTrue(response.body(), json(response).get("warnings").toString().contains("type[0]"));
    }

    @Test
    public void readAllFieldsWithETag() throws Exception {
        HttpResponse<String> response = lookup.get("/api/config/fields");

        assertEquals(200, response.statusCode());
        assertTrue("a map from name to field", json(response).isObject());
        assertTrue(json(response).has("label"));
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
        HttpResponse<String> response = lookup.putField(COMMENT);

        assertEquals(201, response.statusCode());
        assertEquals("/api/config/fields/comment", response.headers().firstValue("Location").get());
        assertEquals(200, lookup.get("/api/config/fields/comment").statusCode());
    }

    @Test
    public void yamlBodyIs415() throws Exception {
        HttpResponse<String> response = lookup.put("/api/config/fields/note", "type: string\n", "application/yaml");

        assertEquals(response.body(), 415, response.statusCode());
        assertEquals(404, lookup.get("/api/config/fields/note").statusCode());
    }

    @Test
    public void createOnlyWithIfNoneMatch() throws Exception {
        String before = lookup.get("/api/config/fields/label").body();

        HttpResponse<String> response = lookup.send(lookup.builder("/api/config/fields/label",
                "Content-Type", "application/json", "If-None-Match", "*")
                .PUT(java.net.http.HttpRequest.BodyPublishers.ofString("{\"type\":\"string\"}")).build());

        assertEquals(response.body(), 412, response.statusCode());
        assertEquals(before, lookup.get("/api/config/fields/label").body());
    }

    @Test
    public void nameInTheBodyIs400() throws Exception {
        HttpResponse<String> response = lookup.put("/api/config/fields/x", "{\"name\":\"x\"}");

        assertEquals(400, response.statusCode());
        assertTrue(response.body(), response.body().contains("URL"));
    }

    @Test
    public void invalidNameIs400() throws Exception {
        assertEquals(400, lookup.put("/api/config/fields/1abc", "{}").statusCode());
    }

    @Test
    public void jsonEscapesAreAccepted() throws Exception {
        HttpResponse<String> response = lookup.put("/api/config/fields/slash",
                "{\"queries\":[\"SELECT ?s ?l WHERE { ?s <http:\\/\\/example.org\\/p> ?l . #VALUES# }\"]}");

        assertEquals(response.body(), 201, response.statusCode());
        assertTrue(json(lookup.get("/api/config/fields/slash")).get("queries").get(0).get("query").asText()
                .contains("<http://example.org/p>"));
    }

    @Test
    public void duplicateKeyIs400() throws Exception {
        assertEquals(400, lookup.put("/api/config/fields/x", "{\"type\":\"text\",\"type\":\"string\"}").statusCode());
    }

    @Test
    public void unknownPropertyIs400() throws Exception {
        assertEquals(400, lookup.put("/api/config/fields/x", "{\"wieght\":2}").statusCode());
    }

    @Test
    public void invalidJsonIs400() throws Exception {
        assertEquals(400, lookup.put("/api/config/fields/x", "{nope").statusCode());
    }

    @Test
    public void updateField() throws Exception {
        HttpResponse<String> response = lookup.putField(LABEL.replace("\"weight\":10", "\"weight\":3"));

        assertEquals(200, response.statusCode());
        assertEquals(3, json(lookup.get("/api/config/fields/label")).get("search").get("weight").asInt());
    }

    @Test
    public void omittedValuesAreReset() throws Exception {
        lookup.putField(LABEL.replace(",\"highlight\":true", ""));

        assertFalse(json(lookup.get("/api/config/fields/label")).get("search").get("highlight").asBoolean());
    }

    @Test
    public void replaceOnlyWithIfMatchStar() throws Exception {
        assertEquals(412, lookup.putIfMatch("/api/config/fields/nope", "{\"type\":\"text\"}", "*").statusCode());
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
        assertEquals(405, lookup.put("/api/config/fields", "{}").statusCode());
        assertEquals(405, lookup.delete("/api/config/fields").statusCode());
        assertEquals(405, lookup.post("/api/config/fields", "{}").statusCode());
        assertEquals(405, lookup.post("/api/config/fields/label", "{}").statusCode());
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
        assertEquals(200, lookup.putIfMatch("/api/config/fields/label", TestLookup.withoutName(first), etag).statusCode());
        HttpResponse<String> stale = lookup.putIfMatch("/api/config/fields/label", TestLookup.withoutName(second), etag);

        assertEquals(stale.body(), 412, stale.statusCode());
        assertEquals(3, json(lookup.get("/api/config/fields/label")).get("search").get("weight").asInt());
    }

    @Test
    public void ifMatchWithTheCurrentETagOrStarSucceeds() throws Exception {
        HttpResponse<String> read = lookup.get("/api/config/fields/label");
        String etag = read.headers().firstValue("ETag").orElseThrow();

        String body = TestLookup.withoutName(LABEL);
        HttpResponse<String> updated = lookup.putIfMatch("/api/config/fields/label", body, etag);
        assertEquals(200, updated.statusCode());
        assertEquals(200, lookup.putIfMatch("/api/config/fields/label", body, "*").statusCode());
    }
}
