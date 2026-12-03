package org.dbpedia.lookup.server;

import static org.dbpedia.lookup.server.OpenApiContract.assertResponse;
import static org.dbpedia.lookup.server.OpenApiContract.assertStatus;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.dbpedia.lookup.Main;
import org.dbpedia.lookup.config.Json;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import io.swagger.parser.OpenAPIParser;
import io.swagger.v3.parser.core.models.ParseOptions;
import io.swagger.v3.parser.core.models.SwaggerParseResult;

/** Scenarios of the api-description spec and the checks that keep the document complete. */
public class ApiDescriptionTest {

    private static TestLookup lookup;

    private static JsonNode document;

    @BeforeClass
    public static void start() throws Exception {
        lookup = TestLookup.start();
        document = TestLookup.json(lookup.get("/api"));
    }

    @AfterClass
    public static void stop() throws Exception {
        lookup.close();
    }

    @Test
    public void versionMatches() {
        assertEquals(Main.getVersion(), document.get("info").get("version").asText());
        assertEquals("/", document.get("servers").get(0).get("url").asText());
    }

    @Test
    public void validDocument() {
        ParseOptions options = new ParseOptions();
        options.setResolve(true);
        SwaggerParseResult result = new OpenAPIParser().readContents(Json.writeJson(document), null, options);

        assertTrue(String.valueOf(result.getMessages()), result.getMessages() == null || result.getMessages().isEmpty());
        assertEquals("3.1.0", result.getOpenAPI().getOpenapi());
    }

    @Test
    public void defaultIsJson() throws Exception {
        for (HttpResponse<String> response : List.of(lookup.get("/api"), lookup.get("/api", "Accept", "*/*"))) {
            assertEquals(200, response.statusCode());
            assertTrue(response.headers().firstValue("Content-Type").get().startsWith("application/json"));
            assertEquals("Accept", response.headers().firstValue("Vary").get());
        }
    }

    @Test
    public void yamlOnRequest() throws Exception {
        for (String accept : List.of("application/yaml", "application/vnd.oai.openapi")) {
            HttpResponse<String> response = lookup.get("/api", "Accept", accept);

            assertEquals(200, response.statusCode());
            assertTrue(response.headers().firstValue("Content-Type").get().startsWith("application/yaml"));
            assertEquals(document, Json.readTree(response.body()));
        }
    }

    @Test
    public void qValuesAreHonoured() throws Exception {
        HttpResponse<String> response = lookup.get("/api", "Accept", "text/html;q=0.5, application/yaml");

        assertTrue(response.headers().firstValue("Content-Type").get().startsWith("application/yaml"));
    }

    @Test
    public void unsupportedFormat() throws Exception {
        assertEquals(406, lookup.get("/api", "Accept", "image/png").statusCode());
    }

    @Test
    public void browserOpensTheApiRoot() throws Exception {
        HttpResponse<String> response = lookup.get("/api", "Accept", "text/html,application/xhtml+xml,*/*;q=0.8");

        assertEquals(200, response.statusCode());
        assertTrue(response.headers().firstValue("Content-Type").get().startsWith("text/html"));
        Matcher assets = Pattern.compile("(?:src|href)=\"([^\"]+)\"").matcher(response.body());
        int count = 0;
        while (assets.find()) {
            String asset = assets.group(1);
            assertFalse("only local assets: " + asset, asset.contains("://") || asset.startsWith("//"));
            assertEquals(asset, 200, lookup.get(asset).statusCode());
            count++;
        }
        assertTrue(count >= 3);
    }

    @Test
    public void rootPointsToTheApi() throws Exception {
        for (String path : List.of("/", "/api/")) {
            HttpResponse<String> response = lookup.get(path);
            assertEquals(path, 302, response.statusCode());
            assertEquals("/api", response.headers().firstValue("Location").get());
            assertEquals(ServiceDescriptionLinkFilter.LINK, response.headers().firstValue("Link").get());
        }
        HttpResponse<String> unknown = lookup.get("/openapi.json");
        assertEquals(404, unknown.statusCode());
        assertTrue(unknown.body(), unknown.body().contains("/api"));
        assertEquals(ServiceDescriptionLinkFilter.LINK, unknown.headers().firstValue("Link").get());
    }

    @Test
    public void uiAssetsRejectTraversal() throws Exception {
        assertEquals(404, lookup.get("/api/ui/..%2F..%2Fopenapi.yaml").statusCode());
        assertEquals(404, lookup.get("/api/ui/nope.js").statusCode());
    }

    @Test
    public void linkHeader() throws Exception {
        for (String path : List.of("/api/search?query=x", "/api/config/fields", "/api/config", "/api/config/fields/nope", "/api")) {
            assertEquals(path, ServiceDescriptionLinkFilter.LINK, lookup.get(path).headers().firstValue("Link").orElse(null));
        }
        assertNull(lookup.get("/api/ui/swagger-ui.css").headers().firstValue("Link").orElse(null));
    }

    @Test
    public void noUndocumentedEndpoint() throws Exception {
        try (TestLookup probe = TestLookup.start()) {
            probe.createField(FieldsApiTest.LABEL);
            List<String> problems = OpenApiContract.coverageProblems(document, probe);
            assertTrue(String.join("\n", problems), problems.isEmpty());
        }
    }

    @Test
    public void coverageCheckNoticesARemovedPath() throws Exception {
        ObjectNode copy = document.deepCopy();
        ((ObjectNode) copy.get("paths")).remove("/api/index/clear");
        try (TestLookup probe = TestLookup.start()) {
            List<String> problems = OpenApiContract.coverageProblems(copy, probe);
            assertTrue(problems.toString(), problems.stream().anyMatch(p -> p.contains("/api/index")));
        }
    }

    @Test
    public void examplesMatchSchemas() throws Exception {
        List<String> problems = OpenApiContract.exampleProblems(document);

        assertTrue(String.join("\n", problems), problems.isEmpty());
    }

    @Test
    public void exampleCheckNoticesABrokenOrMissingExample() throws Exception {
        ObjectNode copy = document.deepCopy();
        ObjectNode label = (ObjectNode) copy.at("/components/examples/LabelField/value");
        label.put("type", "fulltext");
        ((ObjectNode) copy.at("/paths/~1api~1config~1fields~1{name}/delete/responses/404")).removeAll();
        ((ObjectNode) copy.at("/paths/~1api~1index~1clear/post/responses/200/content/application~1json")).remove("examples");

        List<String> problems = OpenApiContract.exampleProblems(copy);

        assertTrue(problems.toString(), problems.stream().anyMatch(p -> p.contains("fulltext") || p.contains("type")));
        assertTrue(problems.toString(), problems.stream().anyMatch(p -> p.contains("/api/index/clear") && p.contains("no example")));
    }

    @Test
    public void uniqueVerbFirstOperationIds() {
        Set<String> ids = new HashSet<>();
        Pattern verbFirst = Pattern.compile("^(get|list|create|update|delete|search|refresh|run|rebuild|clear)[A-Z]\\w*$");
        for (JsonNode operation : operations()) {
            String id = operation.path("operationId").asText(null);
            assertTrue("missing operationId: " + operation.path("summary"), id != null);
            assertTrue("not verb-first: " + id, verbFirst.matcher(id).matches());
            assertTrue("duplicate operationId: " + id, ids.add(id));
        }
    }

    @Test
    public void operationsAndPropertiesAreDescribed() {
        List<String> missing = new ArrayList<>();
        for (JsonNode operation : operations()) {
            String id = operation.get("operationId").asText();
            if (!operation.hasNonNull("summary") || !operation.hasNonNull("description")) {
                missing.add(id + ": summary or description");
            }
            for (JsonNode parameter : operation.path("parameters")) {
                if (!OpenApiContract.resolve(document, parameter).hasNonNull("description")) {
                    missing.add(id + ": parameter " + parameter);
                }
            }
            if (operation.has("requestBody")) {
                boolean example = false;
                for (JsonNode media : operation.get("requestBody").get("content")) {
                    example |= media.has("examples");
                }
                if (!example) {
                    missing.add(id + ": request body example");
                }
            }
        }
        Iterator<Map.Entry<String, JsonNode>> schemas = document.at("/components/schemas").fields();
        while (schemas.hasNext()) {
            Map.Entry<String, JsonNode> schema = schemas.next();
            if (!schema.getValue().hasNonNull("description")) {
                missing.add("schema " + schema.getKey());
            }
            Iterator<Map.Entry<String, JsonNode>> properties = schema.getValue().path("properties").fields();
            while (properties.hasNext()) {
                Map.Entry<String, JsonNode> property = properties.next();
                JsonNode value = property.getValue();
                if (!value.hasNonNull("description") && !(value.size() == 1 && value.has("$ref"))) {
                    missing.add("schema " + schema.getKey() + "." + property.getKey());
                }
            }
        }
        assertTrue(String.join("\n", missing), missing.isEmpty());
    }

    @Test
    public void sideEffectsStated() {
        String description = document.at("/paths/~1api~1config~1fields~1{name}/put/description").asText();

        assertTrue(description.contains("later searches"));
        assertTrue(description.contains("later index runs"));
        assertTrue(description.contains("The index is not changed"));
    }

    @Test
    public void createFieldExamples() {
        JsonNode put = document.at("/paths/~1api~1config~1fields~1{name}/put");
        JsonNode example = put.at("/requestBody/content/application~1json/examples/label/$ref");
        JsonNode label = document.at(example.asText().substring(1)).get("value");
        for (String key : List.of("type", "search", "queries")) {
            assertTrue(key, label.has(key));
        }
        assertTrue("the name is in the path", !label.has("name"));
        for (String status : List.of("200", "201", "400")) {
            assertTrue(status, put.get("responses").get(status).at("/content/application~1json/examples").size() > 0);
        }
    }

    @Test
    public void oneErrorSchema() {
        List<String> other = new ArrayList<>();
        for (JsonNode operation : operations()) {
            Iterator<Map.Entry<String, JsonNode>> responses = operation.get("responses").fields();
            while (responses.hasNext()) {
                Map.Entry<String, JsonNode> response = responses.next();
                if (response.getKey().startsWith("4") || response.getKey().startsWith("5")) {
                    JsonNode schema = OpenApiContract.resolve(document, response.getValue())
                            .at("/content/application~1json/schema/$ref");
                    if (!"#/components/schemas/Error".equals(schema.asText())) {
                        other.add(operation.get("operationId").asText() + " " + response.getKey());
                    }
                }
            }
        }
        assertTrue(other.toString(), other.isEmpty());
    }

    @Test
    public void searchExplainsFilteredSearch() {
        String description = document.at("/paths/~1api/get").isMissingNode() ? ""
                : document.at("/paths/~1api~1search/get/description").asText();

        assertTrue(description.contains("query=berlin&type=City&typeExact=true"));
        assertTrue(description.contains("listFields"));
        for (String suffix : List.of("Weight", "Required", "Exact", "Tokenize", "Highlight", "AllowPartialMatch", "Type")) {
            assertTrue(suffix, description.contains("<field>" + suffix));
        }
    }

    @Test
    public void searchResponsesMatchTheDocument() throws Exception {
        assertResponse(document, "get", "/api/search", lookup.get("/api/search?query=x"));
        assertResponse(document, "get", "/api/search", lookup.get("/api/search?query=x&format=XML"));
        assertResponse(document, "post", "/api/search", lookup.form("/api/search", "query", "x"));
        assertResponse(document, "post", "/api/search/refresh", lookup.post("/api/search/refresh", ""));
        assertResponse(document, "get", "/api", lookup.get("/api", "Accept", "image/png"));
    }

    private static List<JsonNode> operations() {
        List<JsonNode> operations = new ArrayList<>();
        for (JsonNode path : document.get("paths")) {
            for (String method : OpenApiContract.METHODS) {
                if (path.has(method)) {
                    operations.add(path.get(method));
                }
            }
        }
        return operations;
    }

    static void status(HttpResponse<String> response, int status) {
        assertStatus(response, status);
    }
}
