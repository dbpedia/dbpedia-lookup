package org.dbpedia.lookup.server;

import java.io.IOException;
import java.io.InputStream;

import org.dbpedia.lookup.config.Json;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * The OpenAPI description of the HTTP API, read from {@code openapi.yaml} on the classpath with
 * {@code info.version} set to the running version. Served at {@code GET /api}.
 */
public final class OpenApiDocument {

    public static final String RESOURCE = "/openapi.yaml";

    private final String json;

    private final String yaml;

    private OpenApiDocument(JsonNode document) {
        this.json = Json.writeJson(document);
        this.yaml = Json.writeYaml(document);
    }

    public static OpenApiDocument load(String version) throws IOException {
        try (InputStream in = OpenApiDocument.class.getResourceAsStream(RESOURCE)) {
            if (in == null) {
                throw new IOException("missing " + RESOURCE + " on the classpath");
            }
            JsonNode document = Json.readTree(in);
            ((ObjectNode) document.get("info")).put("version", version);
            return new OpenApiDocument(document);
        }
    }

    public String json() {
        return json;
    }

    public String yaml() {
        return yaml;
    }
}
