package org.dbpedia.lookup.server;

import static org.junit.Assert.assertEquals;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.dbpedia.lookup.config.Json;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * A Lookup server running in the test JVM on a free port, with a temporary data directory
 * (config.yml and index), and a small HTTP client for it.
 */
public class TestLookup implements AutoCloseable {

    private static final HttpClient CLIENT = HttpClient.newHttpClient();

    public final Path dataPath;

    public final LookupServer server;

    public final String base;

    private TestLookup(Path dataPath, StartupOptions options) throws Exception {
        this.dataPath = dataPath;
        options.setPort(0);
        options.setDataPath(dataPath.toString());
        if (!options.hasIndexPath()) {
            // Keep the index in the temporary directory even if a 1.x file names an indexPath
            options.setIndexPath(dataPath.resolve(StartupOptions.INDEX_DIRECTORY).toString());
        }
        this.server = new LookupServer(options);
        this.server.start();
        this.base = "http://localhost:" + server.getPort();
    }

    public static TestLookup start() throws Exception {
        return start(new StartupOptions());
    }

    public static TestLookup start(StartupOptions options) throws Exception {
        return new TestLookup(Files.createTempDirectory("lookup-data"), options);
    }

    /** Starts a server on an existing data directory, e.g. after a restart. */
    public static TestLookup start(Path dataPath, StartupOptions options) throws Exception {
        return new TestLookup(dataPath, options);
    }

    /** The configuration file in the data directory. */
    public Path configFile() {
        return dataPath.resolve(StartupOptions.CONFIG_FILE);
    }

    public TestLookup restart() throws Exception {
        server.stop();
        return start(dataPath, new StartupOptions());
    }

    /** PUT with an If-Match header. */
    public HttpResponse<String> putIfMatch(String path, String json, String etag) throws IOException, InterruptedException {
        return send(builder(path, "Content-Type", "application/json", "If-Match", etag)
                .PUT(HttpRequest.BodyPublishers.ofString(json)).build());
    }

    @Override
    public void close() throws Exception {
        server.stop();
    }

    // ---- requests

    public HttpResponse<String> get(String path, String... headers) throws IOException, InterruptedException {
        return send(builder(path, headers).GET().build());
    }

    public HttpResponse<String> delete(String path) throws IOException, InterruptedException {
        return send(builder(path).DELETE().build());
    }

    public HttpResponse<String> post(String path, String json) throws IOException, InterruptedException {
        return send(builder(path, "Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json)).build());
    }

    public HttpResponse<String> put(String path, String json) throws IOException, InterruptedException {
        return send(builder(path, "Content-Type", "application/json")
                .PUT(HttpRequest.BodyPublishers.ofString(json)).build());
    }

    public HttpResponse<String> put(String path, String body, String contentType) throws IOException, InterruptedException {
        return send(builder(path, "Content-Type", contentType)
                .PUT(HttpRequest.BodyPublishers.ofString(body)).build());
    }

    /** POST with a URL-encoded form; pairs are name, value, name, value, ... */
    public HttpResponse<String> form(String path, String... pairs) throws IOException, InterruptedException {
        return send(builder(path, "Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(encode(pairs))).build());
    }

    /** POST with a multipart form; pairs are name, value, name, value, ... */
    public HttpResponse<String> multipart(String path, String... pairs) throws IOException, InterruptedException {
        String boundary = "lookup-test-boundary";
        StringBuilder body = new StringBuilder();
        for (int i = 0; i < pairs.length; i += 2) {
            body.append("--").append(boundary).append("\r\n")
                    .append("Content-Disposition: form-data; name=\"").append(pairs[i]).append("\"\r\n\r\n")
                    .append(pairs[i + 1]).append("\r\n");
        }
        body.append("--").append(boundary).append("--\r\n");
        return send(builder(path, "Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofString(body.toString())).build());
    }

    public HttpResponse<String> send(HttpRequest request) throws IOException, InterruptedException {
        return CLIENT.send(request, HttpResponse.BodyHandlers.ofString());
    }

    public HttpRequest.Builder builder(String path, String... headers) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(base + path));
        if (headers.length > 0) {
            builder.headers(headers);
        }
        return builder;
    }

    /** Searches with query parameters (pairs) and returns the JSON result. */
    public JsonNode search(String... pairs) throws Exception {
        HttpResponse<String> response = get("/api/search?" + encode(pairs));
        assertEquals(response.body(), 200, response.statusCode());
        return Json.readTree(response.body());
    }

    /** The ids of the documents in a search result. */
    public static List<String> ids(JsonNode result) {
        List<String> ids = new ArrayList<>();
        for (JsonNode doc : result.get("docs")) {
            ids.add(first(doc, "id"));
        }
        return ids;
    }

    /** All values of a field of a document in a search result. */
    public static List<String> values(JsonNode doc, String field) {
        List<String> values = new ArrayList<>();
        JsonNode node = doc.get(field);
        if (node == null) {
            return values;
        }
        for (JsonNode value : node) {
            values.add(value.isObject() ? value.get("value").asText() : value.asText());
        }
        return values;
    }

    public static String first(JsonNode doc, String field) {
        List<String> values = values(doc, field);
        return values.isEmpty() ? null : values.get(0);
    }

    /** The document with the id from a search for it, or null. */
    public JsonNode document(String id) throws Exception {
        JsonNode result = search("id", id, "idExact", "true");
        for (JsonNode doc : result.get("docs")) {
            if (id.equals(first(doc, "id"))) {
                return doc;
            }
        }
        return null;
    }

    public static JsonNode json(HttpResponse<String> response) throws IOException {
        return Json.readTree(response.body());
    }

    public static String encode(String... pairs) {
        StringBuilder query = new StringBuilder();
        for (int i = 0; i < pairs.length; i += 2) {
            if (query.length() > 0) {
                query.append('&');
            }
            query.append(URLEncoder.encode(pairs[i], StandardCharsets.UTF_8)).append('=')
                    .append(URLEncoder.encode(pairs[i + 1], StandardCharsets.UTF_8));
        }
        return query.toString();
    }

    /** Writes Turtle to a temporary file and returns its path. */
    public static Path turtle(String content) throws IOException {
        Path dir = Files.createTempDirectory("lookup-data");
        Path file = dir.resolve("data.ttl");
        Files.writeString(file, content);
        return file;
    }

    /** Name of the data source the tests define. */
    public static final String SOURCE = "data";

    /** Adds the data source "data": a Turtle file, loaded into memory on each run. */
    public void memoryDataSource(Path file) throws Exception {
        HttpResponse<String> response = put("/api/config/dataSources/" + SOURCE,
                "{\"mode\":\"memory\",\"dataPath\":" + Json.writeJson(file.toString()) + "}");
        assertEquals(response.body(), 200 / 100, response.statusCode() / 100);
    }

    /** Creates a field from a definition with "name" (the tests keep it there for readability). */
    public void createField(String json) throws Exception {
        HttpResponse<String> response = putField(json);
        assertEquals(response.body(), 201, response.statusCode());
    }

    /** PUT /api/config/fields/{name} with the name taken out of the definition. */
    public HttpResponse<String> putField(String json) throws Exception {
        return put("/api/config/fields/" + nameOf(json), withoutName(json));
    }

    public static String nameOf(String json) throws IOException {
        return Json.readJson(json).get("name").asText();
    }

    /** The definition without its "name", as the API expects it. */
    public static String withoutName(String json) throws IOException {
        com.fasterxml.jackson.databind.node.ObjectNode node = (com.fasterxml.jackson.databind.node.ObjectNode) Json.readJson(json);
        node.remove("name");
        return node.toString();
    }
}
