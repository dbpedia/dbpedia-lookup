package org.dbpedia.lookup.server;

import static org.dbpedia.lookup.server.OpenApiContract.assertResponse;

import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * Sends requests to every documented operation, including the error cases, and validates each
 * response against the status, content type and schema in the OpenAPI document.
 */
public class ContractTest {

    private static JsonNode document;

    private static TestLookup lookup;

    @BeforeClass
    public static void start() throws Exception {
        document = OpenApiContract.document();
        lookup = TestLookup.start();
    }

    @AfterClass
    public static void stop() throws Exception {
        lookup.close();
    }

    private static void check(String method, String path, HttpResponse<String> response) throws Exception {
        assertResponse(document, method, path, response);
    }

    @Test
    public void everyOperationAnswersAsDocumented() throws Exception {
        // Before any configuration
        check("get", "/api/config", lookup.get("/api/config"));
        check("get", "/api/config/dataSources", lookup.get("/api/config/dataSources"));
        check("get", "/api/config/dataSources/{name}", lookup.get("/api/config/dataSources/data"));
        check("get", "/api/config/search", lookup.get("/api/config/search"));
        check("get", "/api/search", lookup.get("/api/search?query=x"));
        check("get", "/api", lookup.get("/api"));
        check("get", "/api", lookup.get("/api", "Accept", "application/yaml"));
        check("get", "/api", lookup.get("/api", "Accept", "text/html"));
        check("get", "/api", lookup.get("/api", "Accept", "image/png"));

        // The whole configuration
        check("put", "/api/config", lookup.put("/api/config", ConfigApiTest.WHOLE_JSON));
        check("put", "/api/config", lookup.put("/api/config", ConfigApiTest.WHOLE_YAML, "application/yaml"));
        check("put", "/api/config", lookup.put("/api/config", "fields: [\n", "application/yaml"));
        check("put", "/api/config", lookup.put("/api/config", "x", "text/plain"));
        check("put", "/api/config", lookup.putIfMatch("/api/config", "{}", "\"nope\""));
        check("put", "/api/config", lookup.put("/api/config", "{}"));

        // Fields
        check("put", "/api/config/fields/{name}", lookup.putField(IndexingTest.ID_FIELD));
        check("put", "/api/config/fields/{name}", lookup.putField(IndexingTest.LABEL_FIELD));
        check("put", "/api/config/fields/{name}", lookup.putField(IndexingTest.POPULATION_FIELD));
        check("put", "/api/config/fields/{name}", lookup.putField(IndexingTest.TYPE_FIELD_UNRESTRICTED));
        check("put", "/api/config/fields/{name}", lookup.putField(IndexingTest.LABEL_FIELD));
        check("put", "/api/config/fields/{name}", lookup.put("/api/config/fields/x", "{\"type\":\"fulltext\"}"));
        check("put", "/api/config/fields/{name}", lookup.put("/api/config/fields/label", "{\"name\":\"title\"}"));
        check("put", "/api/config/fields/{name}", lookup.put("/api/config/fields/x", "type: text\n", "application/yaml"));
        check("put", "/api/config/fields/{name}", lookup.putIfMatch("/api/config/fields/nope", "{}", "*"));
        check("get", "/api/config/fields", lookup.get("/api/config/fields"));
        check("get", "/api/config/fields/{name}", lookup.get("/api/config/fields/label"));
        check("get", "/api/config/fields/{name}", lookup.get("/api/config/fields/nope"));

        // Index runs without a data source
        check("post", "/api/index/run", lookup.form("/api/index/run", "values", IndexingTest.A));
        check("post", "/api/index/rebuild", lookup.form("/api/index/rebuild"));

        // Data sources and settings
        check("put", "/api/config/dataSources/{name}", lookup.put("/api/config/dataSources/data", "{\"mode\":\"sparql\"}"));
        Path data = TestLookup.turtle(IndexingTest.DATA);
        check("put", "/api/config/dataSources/{name}", lookup.put("/api/config/dataSources/data",
                "{\"mode\":\"memory\",\"dataPath\":\"" + data.toString().replace("\\", "\\\\") + "\"}"));
        check("put", "/api/config/dataSources/{name}", lookup.put("/api/config/dataSources/data",
                "{\"mode\":\"memory\",\"dataPath\":\"" + data.toString().replace("\\", "\\\\") + "\"}"));
        check("put", "/api/config/dataSources/{name}", lookup.put("/api/config/dataSources/other",
                "{\"mode\":\"sparql\",\"sparqlEndpoint\":\"http://example.org/sparql\"}"));
        check("get", "/api/config/dataSources", lookup.get("/api/config/dataSources"));
        check("get", "/api/config/dataSources/{name}", lookup.get("/api/config/dataSources/data"));
        check("put", "/api/config/search", lookup.put("/api/config/search", "{\"format\":\"CSV\"}"));
        check("put", "/api/config/search", lookup.put("/api/config/search", "{\"maxResults\":20}"));
        check("get", "/api/config", lookup.get("/api/config"));

        // Index operations
        check("post", "/api/index/rebuild", lookup.form("/api/index/rebuild"));
        check("post", "/api/index/run", lookup.form("/api/index/run", "values", IndexingTest.A));
        check("post", "/api/index/run", lookup.multipart("/api/index/run", "values", IndexingTest.A, "fields", "label"));
        check("post", "/api/index/run", lookup.form("/api/index/run", "fields", "nope"));
        check("post", "/api/index/run", lookup.form("/api/index/run", "values", IndexingTest.A, "fields", "type"));
        check("post", "/api/index/run", lookup.multipart("/api/index/run", "config", "x: 1"));
        check("post", "/api/index/delete", lookup.form("/api/index/delete"));
        check("post", "/api/index/delete", lookup.form("/api/index/delete", "values", IndexingTest.A));

        // Search in every format
        for (String format : new String[] { "JSON", "JSON_FULL", "JSON_RAW", "XML" }) {
            check("get", "/api/search", lookup.get("/api/search?query=Beta&format=" + format));
        }
        check("get", "/api/search", lookup.get("/api/search?query=Beta&populationType=numeric&population=abc"));
        check("post", "/api/search", lookup.form("/api/search", "query", "Beta", "maxResults", "5"));
        check("post", "/api/search/refresh", lookup.post("/api/search/refresh", ""));

        // Partial failure report
        try (StubSparqlEndpoint endpoint = new StubSparqlEndpoint(IndexingTest.DATA)) {
            lookup.put("/api/config/dataSources/data", "{\"mode\":\"sparql\",\"sparqlEndpoint\":\"" + endpoint.url() + "\"}");
            lookup.put("/api/config/fields/label", "{\"queries\":[\"SELECT ?s ?l WHERE { ?s <http://example.org/FAIL> ?l . #VALUES# }\"]}");
            check("post", "/api/index/rebuild", lookup.form("/api/index/rebuild"));
        }

        // Removing
        check("delete", "/api/config/fields/{name}", lookup.delete("/api/config/fields/type"));
        check("delete", "/api/config/fields/{name}", lookup.delete("/api/config/fields/type"));
        check("delete", "/api/config/dataSources/{name}", lookup.delete("/api/config/dataSources/data"));
        check("delete", "/api/config/dataSources/{name}", lookup.delete("/api/config/dataSources/nope"));
        check("post", "/api/index/clear", lookup.form("/api/index/clear"));
        Files.deleteIfExists(data);
    }
}
