package org.dbpedia.lookup.server;

import java.io.IOException;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;

import org.dbpedia.lookup.config.ConfigurationException;
import org.dbpedia.lookup.config.Json;
import org.dbpedia.lookup.config.ValidationResult;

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
