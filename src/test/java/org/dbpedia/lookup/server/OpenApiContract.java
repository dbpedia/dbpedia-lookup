package org.dbpedia.lookup.server;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.dbpedia.lookup.config.Json;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SpecVersion;
import com.networknt.schema.ValidationMessage;

/**
 * Checks that keep the OpenAPI document honest: route coverage in both directions, examples
 * valid against their schemas, and real responses valid against the documented schemas.
 */
public final class OpenApiContract {

    static final List<String> METHODS = List.of("get", "post", "put", "delete");

    private static final JsonSchemaFactory FACTORY = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012);

    private OpenApiContract() {
    }

    /** The document as shipped in the jar. */
    public static JsonNode document() throws IOException {
        try (InputStream in = OpenApiContract.class.getResourceAsStream("/openapi.yaml")) {
            return Json.readTree(in);
        }
    }

    /** Follows a local {@code $ref} (e.g. to components/responses). */
    static JsonNode resolve(JsonNode document, JsonNode node) {
        while (node != null && node.has("$ref") && node.size() == 1) {
            String ref = node.get("$ref").asText();
            if (!ref.startsWith("#/")) {
                throw new IllegalArgumentException("only local refs: " + ref);
            }
            node = document.at(ref.substring(1));
            if (node.isMissingNode()) {
                throw new IllegalArgumentException("unresolved ref " + ref);
            }
        }
        return node;
    }

    /** Problems with a value against a schema node of the document (refs resolved against it). */
    static List<String> validate(JsonNode document, JsonNode schema, JsonNode value) {
        ObjectNode root = schema.deepCopy();
        if (root.has("components")) {
            throw new IllegalStateException("schema already has components");
        }
        root.set("components", document.get("components"));
        JsonSchema compiled = FACTORY.getSchema(root);
        List<String> problems = new ArrayList<>();
        Set<ValidationMessage> messages = compiled.validate(value);
        for (ValidationMessage message : messages) {
            problems.add(message.getMessage());
        }
        return problems;
    }

    /** The documented operation, or null. */
    static JsonNode operation(JsonNode document, String method, String path) {
        JsonNode item = document.get("paths").get(path);
        return item == null ? null : item.get(method.toLowerCase(Locale.ROOT));
    }

    /**
     * Asserts that a response is documented for the operation (status and content type) and
     * that its JSON body is valid against the documented schema.
     */
    public static void assertResponse(JsonNode document, String method, String path, HttpResponse<String> response)
            throws IOException {
        JsonNode operation = operation(document, method, path);
        assertNotNull("undocumented operation " + method + " " + path, operation);
        String status = String.valueOf(response.statusCode());
        JsonNode documented = resolve(document, operation.get("responses").get(status));
        assertNotNull(method + " " + path + ": status " + status + " is not documented; body: " + response.body(),
                documented);
        JsonNode content = documented.get("content");
        if (content == null) {
            assertTrue(method + " " + path + " " + status + ": documented without body",
                    response.body() == null || response.body().isBlank());
            return;
        }
        String contentType = response.headers().firstValue("Content-Type").orElse("").split(";")[0].trim();
        JsonNode media = content.get(contentType);
        assertNotNull(method + " " + path + " " + status + ": content type '" + contentType + "' is not documented",
                media);
        if (contentType.equals("application/json")) {
            List<String> problems = validate(document, media.get("schema"), Json.readTree(response.body()));
            assertTrue(method + " " + path + " " + status + ": " + problems + "\n" + response.body(), problems.isEmpty());
        }
    }

    /** Problems with the examples: every example must be valid against the schema next to it. */
    public static List<String> exampleProblems(JsonNode document) throws IOException {
        List<String> problems = new ArrayList<>();
        Iterator<Map.Entry<String, JsonNode>> paths = document.get("paths").fields();
        while (paths.hasNext()) {
            Map.Entry<String, JsonNode> path = paths.next();
            for (String method : METHODS) {
                JsonNode operation = path.getValue().get(method);
                if (operation == null) {
                    continue;
                }
                String where = method.toUpperCase(Locale.ROOT) + " " + path.getKey();
                JsonNode body = resolve(document, operation.get("requestBody"));
                if (body != null) {
                    checkContent(document, where + " request", body.get("content"), problems);
                }
                Iterator<Map.Entry<String, JsonNode>> responses = operation.get("responses").fields();
                while (responses.hasNext()) {
                    Map.Entry<String, JsonNode> response = responses.next();
                    JsonNode resolved = resolve(document, response.getValue());
                    checkContent(document, where + " " + response.getKey(), resolved.get("content"), problems);
                }
                for (JsonNode parameter : operation.path("parameters")) {
                    JsonNode resolved = resolve(document, parameter);
                    if (resolved.has("example")) {
                        for (String problem : validate(document, resolved.get("schema"), resolved.get("example"))) {
                            problems.add(where + " parameter " + resolved.get("name").asText() + ": " + problem);
                        }
                    }
                }
            }
        }
        return problems;
    }

    private static void checkContent(JsonNode document, String where, JsonNode content, List<String> problems)
            throws IOException {
        if (content == null) {
            return;
        }
        Iterator<Map.Entry<String, JsonNode>> media = content.fields();
        while (media.hasNext()) {
            Map.Entry<String, JsonNode> entry = media.next();
            JsonNode schema = entry.getValue().get("schema");
            JsonNode examples = entry.getValue().get("examples");
            if (examples == null || examples.size() == 0) {
                problems.add(where + " " + entry.getKey() + ": no example");
                continue;
            }
            Iterator<Map.Entry<String, JsonNode>> named = examples.fields();
            while (named.hasNext()) {
                Map.Entry<String, JsonNode> example = named.next();
                JsonNode value = resolve(document, example.getValue()).get("value");
                if (value == null) {
                    problems.add(where + " " + entry.getKey() + " example " + example.getKey() + ": no value");
                    continue;
                }
                boolean stringSchema = "string".equals(resolve(document, schema).path("type").asText());
                if (value.isTextual() && !stringSchema && entry.getKey().contains("yaml")) {
                    value = Json.readTree(value.asText());
                }
                for (String problem : validate(document, schema, value)) {
                    problems.add(where + " " + entry.getKey() + " example " + example.getKey() + ": " + problem);
                }
            }
        }
    }

    /** A concrete path for a documented path template. */
    static String concrete(String template) {
        return template.replace("{name}", "label");
    }

    /**
     * Route coverage in both directions: every documented operation is served (not 404/405 for
     * the route), every undocumented method on a documented path answers 405, and every
     * registered route other than the UI assets belongs to a documented path.
     */
    public static List<String> coverageProblems(JsonNode document, TestLookup lookup) throws Exception {
        List<String> problems = new ArrayList<>();
        Iterator<Map.Entry<String, JsonNode>> paths = document.get("paths").fields();
        List<String> documentedPaths = new ArrayList<>();
        while (paths.hasNext()) {
            Map.Entry<String, JsonNode> path = paths.next();
            documentedPaths.add(path.getKey());
            for (String method : METHODS) {
                boolean documented = path.getValue().has(method);
                HttpResponse<String> response = probe(lookup, method, concrete(path.getKey()));
                int status = response.statusCode();
                if (documented && (status == 405 || (status == 404 && !path.getValue().get(method).get("responses").has("404")))) {
                    problems.add(method.toUpperCase(Locale.ROOT) + " " + path.getKey() + " is documented but answers " + status);
                }
                if (!documented && status != 405) {
                    problems.add(method.toUpperCase(Locale.ROOT) + " " + path.getKey() + " is not documented but answers " + status);
                }
            }
        }
        for (String endpoint : lookup.server.getEndpoints()) {
            if (!documentedPaths.contains(endpoint)) {
                problems.add("endpoint " + endpoint + " is not documented");
            }
        }
        for (String route : lookup.server.getRoutes()) {
            if (!route.startsWith("/api") || route.startsWith(SwaggerUiServlet.PATH)) {
                continue;
            }
            String base = route.endsWith("/*") ? route.substring(0, route.length() - 2) : route;
            if (lookup.server.getEndpoints().stream().noneMatch(e -> e.equals(base) || e.startsWith(base + "/"))) {
                problems.add("route " + route + " serves no known endpoint");
            }
        }
        return problems;
    }

    private static HttpResponse<String> probe(TestLookup lookup, String method, String path) throws Exception {
        HttpRequest.Builder builder = lookup.builder(path, "Content-Type", "application/json");
        switch (method) {
            case "post":
                builder.POST(HttpRequest.BodyPublishers.ofString(""));
                break;
            case "put":
                builder.PUT(HttpRequest.BodyPublishers.ofString("{}"));
                break;
            case "delete":
                builder.DELETE();
                break;
            default:
                builder.GET();
                break;
        }
        return lookup.send(builder.build());
    }

    static void assertStatus(HttpResponse<String> response, int status) {
        assertEquals(response.body(), status, response.statusCode());
    }
}
