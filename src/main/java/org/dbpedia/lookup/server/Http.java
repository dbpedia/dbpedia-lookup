package org.dbpedia.lookup.server;

import java.io.IOException;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;

import org.dbpedia.lookup.config.ConfigurationException;
import org.dbpedia.lookup.config.Json;
import org.dbpedia.lookup.config.ValidationResult;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/** Small helpers shared by the API servlets. */
final class Http {

    static final String JSON = "application/json";

    private Http() {
    }

    static String body(HttpServletRequest req) throws IOException {
        return new String(req.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
    }

    static void json(HttpServletResponse resp, int status, Object value) throws IOException {
        resp.setStatus(status);
        resp.setCharacterEncoding("UTF-8");
        resp.setContentType(JSON);
        try (PrintWriter out = resp.getWriter()) {
            out.println(Json.writeJson(value));
        }
    }

    /** Writes a value with an ETag over its canonical form. */
    static void jsonWithETag(HttpServletResponse resp, int status, Object value) throws IOException {
        resp.setHeader("ETag", "\"" + Json.etag(value) + "\"");
        json(resp, status, value);
    }

    /**
     * Checks the conditional headers of a write against the current value (null if it does not
     * exist), so a client never overwrites a change it has not seen. Call it inside
     * {@code ConfigurationStore.atomically}.
     * <ul>
     * <li>{@code If-Match: <etag>}: the value must still have this ETag; {@code *}: it must exist.</li>
     * <li>{@code If-None-Match: *}: the value must not exist (create only).</li>
     * </ul>
     * Otherwise 412.
     */
    static void requirePreconditions(HttpServletRequest req, Object current) {
        String ifMatch = req.getHeader("If-Match");
        if (ifMatch != null && !matches(ifMatch, current)) {
            throw new ConfigurationException(412, current == null
                    ? "If-Match: the resource does not exist"
                    : "If-Match: the resource has changed since it was read (its ETag is different); "
                            + "read it again and apply your change to the current version");
        }
        String ifNoneMatch = req.getHeader("If-None-Match");
        if (ifNoneMatch != null && matches(ifNoneMatch, current)) {
            throw new ConfigurationException(412, "If-None-Match: the resource already exists");
        }
    }

    private static boolean matches(String header, Object current) {
        if (current == null) {
            return false;
        }
        String etag = "\"" + Json.etag(current) + "\"";
        for (String tag : header.split(",")) {
            tag = tag.trim();
            if (tag.equals("*") || tag.equals(etag)) {
                return true;
            }
        }
        return false;
    }

    /** Reads a JSON request body into the type; see {@link #readJsonObject}. */
    static <T> T readJson(HttpServletRequest req, String what, Class<T> type) throws IOException {
        return convert(readJsonObject(req, what), what, type);
    }

    /** Converts a JSON object into the type; 400 for unknown keys or wrong value types. */
    static <T> T convert(JsonNode node, String what, Class<T> type) throws IOException {
        try {
            return Json.convert(node, type);
        } catch (JsonProcessingException e) {
            throw new ConfigurationException(400, what + ": invalid value: " + e.getOriginalMessage());
        }
    }

    /**
     * Reads a JSON request body that must be an object. 415 for another content type, 400 for an
     * empty or invalid body.
     */
    static JsonNode readJsonObject(HttpServletRequest req, String what) throws IOException {
        return readObject(req, what, false);
    }

    /**
     * Reads a JSON or YAML request body that must be an object (a map). 415 for another content
     * type, 400 for an empty or invalid body.
     */
    static JsonNode readJsonOrYamlObject(HttpServletRequest req, String what) throws IOException {
        return readObject(req, what, true);
    }

    private static JsonNode readObject(HttpServletRequest req, String what, boolean allowYaml) throws IOException {
        String mediaType = mediaType(req);
        boolean yaml = allowYaml && isYaml(mediaType);
        if (mediaType != null && !yaml && !mediaType.equals(JSON) && !mediaType.endsWith("+json")) {
            throw new ConfigurationException(415, allowYaml
                    ? "the request body must be JSON (Content-Type: application/json) or YAML (Content-Type: application/yaml), got "
                            + mediaType
                    : "the request body must be JSON (Content-Type: application/json), got " + mediaType);
        }
        String format = yaml ? "YAML map" : "JSON object";
        String body = body(req);
        if (body.isBlank()) {
            throw new ConfigurationException(400, what + ": the request body is empty, send a " + format);
        }
        try {
            JsonNode node = yaml ? Json.readTree(body) : Json.readJson(body);
            if (node == null || !node.isObject()) {
                throw new ConfigurationException(400, what + ": the request body must be a " + format);
            }
            return node;
        } catch (JsonProcessingException e) {
            throw new ConfigurationException(400, what + ": invalid " + (yaml ? "YAML" : "JSON") + ": "
                    + e.getOriginalMessage());
        }
    }

    /** The media type of the request body, lower case without parameters, or null. */
    private static String mediaType(HttpServletRequest req) {
        String contentType = req.getContentType();
        return contentType == null ? null : contentType.split(";")[0].trim().toLowerCase(java.util.Locale.ROOT);
    }

    private static boolean isYaml(String mediaType) {
        return mediaType != null && (mediaType.equals("application/yaml") || mediaType.equals("application/x-yaml")
                || mediaType.equals("text/yaml") || mediaType.equals("text/x-yaml") || mediaType.endsWith("+yaml"));
    }

    static void error(HttpServletResponse resp, ConfigurationException e) throws IOException {
        json(resp, e.getStatus(), e.getResult());
    }

    static void error(HttpServletResponse resp, int status, String message) throws IOException {
        json(resp, status, ValidationResult.error(message));
    }

    /** The path segment after the servlet path, without the leading slash, or null. */
    static String segment(HttpServletRequest req) {
        String info = req.getPathInfo();
        if (info == null || info.equals("/") || info.isEmpty()) {
            return null;
        }
        return info.substring(1);
    }
}
