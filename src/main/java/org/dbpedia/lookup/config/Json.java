package org.dbpedia.lookup.config;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import com.fasterxml.jackson.dataformat.yaml.YAMLGenerator;
import com.fasterxml.jackson.dataformat.yaml.YAMLMapper;

/**
 * Reading and writing of configuration objects. Request bodies and files are read as YAML, which
 * also accepts JSON. Unknown properties are rejected, so a typo in a key is an error instead of a
 * silently ignored value.
 */
public final class Json {

    private static final ObjectMapper YAML = new ObjectMapper(new YAMLFactory());

    private static final ObjectMapper YAML_OUT = YAMLMapper.builder()
            .disable(YAMLGenerator.Feature.WRITE_DOC_START_MARKER)
            .enable(YAMLGenerator.Feature.MINIMIZE_QUOTES)
            .enable(YAMLGenerator.Feature.LITERAL_BLOCK_STYLE)
            .enable(YAMLGenerator.Feature.ALWAYS_QUOTE_NUMBERS_AS_STRINGS)
            .build();

    private static final ObjectMapper JSON = JsonMapper.builder()
            .enable(SerializationFeature.INDENT_OUTPUT)
            .build();

    private static final ObjectMapper CANONICAL = JsonMapper.builder()
            .enable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY)
            .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
            .build();

    private Json() {
    }

    public static <T> T readYaml(String content, Class<T> type) throws IOException {
        return YAML.readValue(content, type);
    }

    public static <T> T readYaml(InputStream content, Class<T> type) throws IOException {
        return YAML.readValue(content, type);
    }

    public static JsonNode readTree(String content) throws IOException {
        return YAML.readTree(content);
    }

    public static JsonNode readTree(InputStream content) throws IOException {
        return YAML.readTree(content);
    }

    public static <T> T convert(JsonNode node, Class<T> type) throws IOException {
        return YAML.treeToValue(node, type);
    }

    public static JsonNode toTree(Object value) {
        return JSON.valueToTree(value);
    }

    public static String writeJson(Object value) {
        try {
            return JSON.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    public static String writeYaml(Object value) {
        try {
            return YAML_OUT.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Compact JSON with sorted keys: the same value always gives the same string. */
    public static String canonical(Object value) {
        try {
            JsonNode tree = CANONICAL.valueToTree(value);
            Object normalized = CANONICAL.treeToValue(tree, Object.class);
            return CANONICAL.writeValueAsString(normalized);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Hex SHA-256 of the canonical form, used as ETag. */
    public static String etag(Object value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(canonical(value).getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (byte b : hash) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
