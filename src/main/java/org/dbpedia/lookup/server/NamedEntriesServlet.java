package org.dbpedia.lookup.server;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.dbpedia.lookup.config.ConfigurationException;
import org.dbpedia.lookup.config.ConfigurationStore;
import org.dbpedia.lookup.config.LookupConfiguration;
import org.dbpedia.lookup.config.Validation;
import org.dbpedia.lookup.config.ValidationResult;

import com.fasterxml.jackson.databind.JsonNode;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * A map of named configuration entries below {@code /api/config}, such as the fields or the
 * data sources. The URL mirrors the configuration document: {@code /api/config/fields/label} is
 * {@code fields.label} in {@code config.yml}.
 * <ul>
 * <li>{@code GET} on the collection: all entries as a map from name to definition;</li>
 * <li>{@code GET /{name}}: one entry;</li>
 * <li>{@code PUT /{name}}: create (201) or replace (200) it; {@code If-None-Match: *} only
 * creates, {@code If-Match} only replaces;</li>
 * <li>{@code DELETE /{name}}: remove it (204).</li>
 * </ul>
 * A change only changes the configuration. Bodies are JSON; the name is in the URL, not in the
 * body.
 */
abstract class NamedEntriesServlet<T> extends HttpServlet {

    private static final long serialVersionUID = 1L;

    /** The paths this kind of servlet serves below its mapping. */
    static final List<String> SUBPATHS = List.of("", "/{name}");

    protected ConfigurationStore store;

    @Override
    public void init() throws ServletException {
        store = (ConfigurationStore) getServletContext().getAttribute(LookupServer.ATTRIBUTE_STORE);
    }

    /** Singular noun for messages, e.g. "field". */
    protected abstract String kind();

    /** The collection path, e.g. "/api/config/fields". */
    protected abstract String path();

    /** The key of the entry in write responses, e.g. "field". */
    protected abstract String responseKey();

    protected abstract Class<T> type();

    protected abstract Map<String, T> all(LookupConfiguration snapshot);

    protected abstract T one(LookupConfiguration snapshot, String name);

    protected abstract ConfigurationStore.Change put(String name, T value);

    protected abstract void delete(String name);

    @Override
    protected void doGet(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        String name = Http.segment(req);
        LookupConfiguration snapshot = store.get();
        if (name == null) {
            Http.jsonWithETag(resp, HttpServletResponse.SC_OK, all(snapshot));
            return;
        }
        T value = one(snapshot, name);
        if (value == null) {
            Http.error(resp, HttpServletResponse.SC_NOT_FOUND, notFound(name));
            return;
        }
        Http.jsonWithETag(resp, HttpServletResponse.SC_OK, value);
    }

    @Override
    protected void doPost(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        String name = Http.segment(req);
        if (name == null) {
            methodNotAllowed(resp, "GET", "create a " + kind() + " with PUT " + path() + "/{name}");
        } else {
            methodNotAllowed(resp, "GET, PUT, DELETE", "use PUT to create or replace it");
        }
    }

    @Override
    protected void doPut(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        String name = Http.segment(req);
        if (name == null) {
            methodNotAllowed(resp, "GET", "change one " + kind() + " at a time with PUT " + path() + "/{name}");
            return;
        }
        try {
            ValidationResult names = Validation.validateName(kind(), name);
            if (!names.isValid()) {
                throw new ConfigurationException(400, names);
            }
            JsonNode body = Http.readJsonObject(req, name);
            if (body.has("name")) {
                throw new ConfigurationException(400, name + ": the name is in the URL; leave name out of the body"
                        + " (to rename, create the new " + kind() + " and delete the old one)");
            }
            T value = Http.convert(body, name, type());
            ConfigurationStore.Change change = store.atomically(() -> {
                Http.requirePreconditions(req, one(store.get(), name));
                return put(name, value);
            });
            if (change.isCreated()) {
                resp.setHeader("Location", path() + "/" + name);
            }
            T stored = one(store.get(), name);
            Map<String, Object> response = new LinkedHashMap<>();
            response.put(responseKey(), stored);
            response.put("warnings", change.getResult().getWarnings());
            resp.setHeader("ETag", "\"" + org.dbpedia.lookup.config.Json.etag(stored) + "\"");
            Http.json(resp, change.isCreated() ? HttpServletResponse.SC_CREATED : HttpServletResponse.SC_OK, response);
        } catch (ConfigurationException e) {
            Http.error(resp, e);
        }
    }

    @Override
    protected void doDelete(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        String name = Http.segment(req);
        if (name == null) {
            methodNotAllowed(resp, "GET", "delete one " + kind() + " at a time with DELETE " + path() + "/{name}");
            return;
        }
        try {
            store.atomically(() -> {
                Http.requirePreconditions(req, one(store.get(), name));
                delete(name);
                return null;
            });
            resp.setStatus(HttpServletResponse.SC_NO_CONTENT);
        } catch (ConfigurationException e) {
            Http.error(resp, e);
        }
    }

    protected String notFound(String name) {
        return kind() + " '" + name + "' does not exist, create it with PUT " + path() + "/" + name;
    }

    private static void methodNotAllowed(HttpServletResponse resp, String allowed, String hint) throws IOException {
        resp.setHeader("Allow", allowed);
        Http.error(resp, HttpServletResponse.SC_METHOD_NOT_ALLOWED, "method not allowed here: " + hint);
    }
}
