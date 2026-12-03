package org.dbpedia.lookup.server;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.dbpedia.lookup.config.ConfigurationException;
import org.dbpedia.lookup.config.ConfigurationStore;
import org.dbpedia.lookup.config.FieldDefinition;
import org.dbpedia.lookup.config.Json;
import org.dbpedia.lookup.config.ValidationResult;

import com.fasterxml.jackson.core.JsonProcessingException;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * {@code /api/config/fields}: create, read, update and delete field definitions. A change only changes
 * the configuration; it never indexes or removes anything.
 */
public class FieldsServlet extends HttpServlet {

    private static final long serialVersionUID = 1L;

    /** The paths this servlet serves below its mapping. */
    static final List<String> SUBPATHS = List.of("", "/{name}");

    private ConfigurationStore store;

    @Override
    public void init() throws ServletException {
        store = (ConfigurationStore) getServletContext().getAttribute(LookupServer.ATTRIBUTE_STORE);
    }

    @Override
    protected void doGet(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        String name = Http.segment(req);
        if (name == null) {
            List<FieldDefinition> fields = store.get().getFields();
            Http.jsonWithETag(resp, HttpServletResponse.SC_OK, fields);
            return;
        }
        FieldDefinition field = store.get().getField(name);
        if (field == null) {
            Http.error(resp, HttpServletResponse.SC_NOT_FOUND, "field '" + name + "' does not exist");
            return;
        }
        Http.jsonWithETag(resp, HttpServletResponse.SC_OK, field);
    }

    @Override
    protected void doPost(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        if (Http.segment(req) != null) {
            methodNotAllowed(resp, "GET, PUT, DELETE");
            return;
        }
        try {
            FieldDefinition field = read(req);
            ValidationResult result = store.atomically(() -> {
                Http.requireMatch(req, store.get().getFields());
                return store.createField(field);
            });
            resp.setHeader("Location", "/api/config/fields/" + field.getName());
            respond(resp, HttpServletResponse.SC_CREATED, field.getName(), result);
        } catch (ConfigurationException e) {
            Http.error(resp, e);
        }
    }

    @Override
    protected void doPut(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        String name = Http.segment(req);
        if (name == null) {
            methodNotAllowed(resp, "GET, POST");
            return;
        }
        try {
            FieldDefinition field = read(req);
            ValidationResult result = store.atomically(() -> {
                Http.requireMatch(req, store.get().getField(name));
                return store.updateField(name, field);
            });
            respond(resp, HttpServletResponse.SC_OK, name, result);
        } catch (ConfigurationException e) {
            Http.error(resp, e);
        }
    }

    @Override
    protected void doDelete(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        String name = Http.segment(req);
        if (name == null) {
            methodNotAllowed(resp, "GET, POST");
            return;
        }
        try {
            store.atomically(() -> {
                Http.requireMatch(req, store.get().getField(name));
                store.deleteField(name);
                return null;
            });
            resp.setStatus(HttpServletResponse.SC_NO_CONTENT);
        } catch (ConfigurationException e) {
            Http.error(resp, e);
        }
    }

    private FieldDefinition read(HttpServletRequest req) throws IOException {
        String body = Http.body(req);
        if (body.isBlank()) {
            throw new ConfigurationException(400, "the request body is empty, send a field definition as JSON or YAML");
        }
        try {
            FieldDefinition field = Json.readYaml(body, FieldDefinition.class);
            if (field == null) {
                throw new ConfigurationException(400, "the request body is not a field definition");
            }
            return field;
        } catch (JsonProcessingException e) {
            throw new ConfigurationException(400, "the request body is not a valid field definition: " + e.getOriginalMessage());
        }
    }

    private void respond(HttpServletResponse resp, int status, String name, ValidationResult result) throws IOException {
        FieldDefinition stored = store.get().getField(name);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("field", stored);
        body.put("warnings", result.getWarnings());
        resp.setHeader("ETag", "\"" + Json.etag(stored) + "\"");
        Http.json(resp, status, body);
    }

    private static void methodNotAllowed(HttpServletResponse resp, String allowed) throws IOException {
        resp.setHeader("Allow", allowed);
        Http.error(resp, HttpServletResponse.SC_METHOD_NOT_ALLOWED,
                "method not allowed here, use " + allowed);
    }
}
