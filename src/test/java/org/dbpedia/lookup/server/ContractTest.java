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
        check("get", "/api/settings", lookup.get("/api/settings"));
        check("get", "/api/settings/dataSource", lookup.get("/api/settings/dataSource"));
        check("get", "/api/settings/search", lookup.get("/api/settings/search"));
        check("get", "/api/search", lookup.get("/api/search?query=x"));
        check("get", "/api", lookup.get("/api"));
        check("get", "/api", lookup.get("/api", "Accept", "application/yaml"));
        check("get", "/api", lookup.get("/api", "Accept", "text/html"));
        check("get", "/api", lookup.get("/api", "Accept", "image/png"));

        // Fields
        check("post", "/api/fields", lookup.post("/api/fields", IndexingTest.ID_FIELD));
        check("post", "/api/fields", lookup.post("/api/fields", IndexingTest.LABEL_FIELD));
        check("post", "/api/fields", lookup.post("/api/fields", IndexingTest.POPULATION_FIELD));
        check("post", "/api/fields", lookup.post("/api/fields", IndexingTest.TYPE_FIELD_UNRESTRICTED));
        check("post", "/api/fields", lookup.post("/api/fields", IndexingTest.LABEL_FIELD));
        check("post", "/api/fields", lookup.post("/api/fields", "{\"type\":\"fulltext\"}"));
        check("get", "/api/fields", lookup.get("/api/fields"));
        check("get", "/api/fields/{name}", lookup.get("/api/fields/label"));
        check("get", "/api/fields/{name}", lookup.get("/api/fields/nope"));
        check("put", "/api/fields/{name}", lookup.put("/api/fields/label", IndexingTest.LABEL_FIELD));
        check("put", "/api/fields/{name}", lookup.put("/api/fields/label", "{\"name\":\"title\"}"));
        check("put", "/api/fields/{name}", lookup.put("/api/fields/nope", "{}"));

        // Index runs without a data source
        check("post", "/api/index/run", lookup.form("/api/index/run", "values", IndexingTest.A));
        check("post", "/api/index/rebuild", lookup.form("/api/index/rebuild"));

        // Settings
        check("put", "/api/settings/dataSource", lookup.put("/api/settings/dataSource", "{\"mode\":\"sparql\"}"));
        Path data = TestLookup.turtle(IndexingTest.DATA);
        check("put", "/api/settings/dataSource", lookup.put("/api/settings/dataSource",
                "{\"mode\":\"memory\",\"dataPath\":\"" + data.toString().replace("\\", "\\\\") + "\",\"indexPath\":\"/x\"}"));
        check("get", "/api/settings/dataSource", lookup.get("/api/settings/dataSource"));
        check("put", "/api/settings/search", lookup.put("/api/settings/search", "{\"format\":\"CSV\"}"));
        check("put", "/api/settings/search", lookup.put("/api/settings/search", "{\"maxResults\":20}"));
        check("put", "/api/settings/search", lookup.put("/api/settings/search", "maxResults: 20\n", "application/yaml"));
        check("get", "/api/settings", lookup.get("/api/settings"));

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
            lookup.put("/api/settings/dataSource", "{\"mode\":\"sparql\",\"sparqlEndpoint\":\"" + endpoint.url() + "\"}");
            lookup.put("/api/fields/label", "{\"queries\":[\"SELECT ?s ?l WHERE { ?s <http://example.org/FAIL> ?l . #VALUES# }\"]}");
            check("post", "/api/index/rebuild", lookup.form("/api/index/rebuild"));
        }

        // Removing
        check("delete", "/api/fields/{name}", lookup.delete("/api/fields/type"));
        check("delete", "/api/fields/{name}", lookup.delete("/api/fields/type"));
        check("post", "/api/index/clear", lookup.form("/api/index/clear"));
        Files.deleteIfExists(data);
    }
}
