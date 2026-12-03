package org.dbpedia.lookup.server;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.dbpedia.lookup.config.ConfigurationException;
import org.dbpedia.lookup.config.ConfigurationStore;
import org.dbpedia.lookup.config.DataSource;
import org.dbpedia.lookup.config.Json;
import org.dbpedia.lookup.config.LookupConfiguration;
import org.dbpedia.lookup.config.SearchSettings;
import org.dbpedia.lookup.config.ValidationResult;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * {@code /api/config}: the whole configuration (read only), and the two settings blocks
 * {@code dataSource} and {@code search}, each read and replaced on its own. The fields live
 * below it, in {@link FieldsServlet} on {@code /api/config/fields}. A change only changes the
 * configuration.
 */
public class ConfigServlet extends HttpServlet {

    private static final long serialVersionUID = 1L;

    static final String DATA_SOURCE = "dataSource";

    static final String SEARCH = "search";

    static final String FIELDS = "fields";

    /** The paths this servlet serves below its mapping. */
    static final List<String> SUBPATHS = List.of("", "/" + DATA_SOURCE, "/" + SEARCH);

    private ConfigurationStore store;

    @Override
    public void init() throws ServletException {
        store = (ConfigurationStore) getServletContext().getAttribute(LookupServer.ATTRIBUTE_STORE);
    }

    @Override
    protected void doGet(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        String block = Http.segment(req);
        LookupConfiguration snapshot = store.get();

        if (block == null) {
            // Same structure as a -c file
            Map<String, Object> body = new LinkedHashMap<>();
            body.put(DATA_SOURCE, snapshot.getDataSource());
            body.put(SEARCH, snapshot.getSearch());
            body.put(FIELDS, snapshot.getFields());
            Http.jsonWithETag(resp, HttpServletResponse.SC_OK, body);
        } else if (DATA_SOURCE.equals(block)) {
            DataSource dataSource = snapshot.getDataSource();
            if (dataSource == null) {
                Http.error(resp, HttpServletResponse.SC_NOT_FOUND,
                        "no data source is configured, set one with PUT /api/config/dataSource");
                return;
            }
            Http.jsonWithETag(resp, HttpServletResponse.SC_OK, dataSource);
        } else if (SEARCH.equals(block)) {
            Http.jsonWithETag(resp, HttpServletResponse.SC_OK, snapshot.getSearch());
        } else {
            unknown(resp, block);
        }
    }

    @Override
    protected void doPut(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        String block = Http.segment(req);
        if (block == null) {
            resp.setHeader("Allow", "GET");
            Http.error(resp, HttpServletResponse.SC_METHOD_NOT_ALLOWED,
                    "change one part at a time: PUT /api/config/dataSource, PUT /api/config/search, "
                            + "or POST /api/config/fields and PUT /api/config/fields/{name}");
            return;
        }
        if (!DATA_SOURCE.equals(block) && !SEARCH.equals(block)) {
            unknown(resp, block);
            return;
        }
        try {
            ValidationResult warnings = new ValidationResult();
            JsonNode body = read(req, block, warnings);
            Object value;
            if (DATA_SOURCE.equals(block)) {
                DataSource dataSource = convert(body, DataSource.class);
                value = store.atomically(() -> {
                    Http.requireMatch(req, store.get().getDataSource());
                    warnings.merge(store.setDataSource(dataSource));
                    return store.get().getDataSource();
                });
            } else {
                SearchSettings search = convert(body, SearchSettings.class);
                value = store.atomically(() -> {
                    Http.requireMatch(req, store.get().getSearch());
                    warnings.merge(store.setSearch(search));
                    return store.get().getSearch();
                });
            }
            Map<String, Object> response = new LinkedHashMap<>();
            response.put(block, value);
            response.put("warnings", warnings.getWarnings());
            resp.setHeader("ETag", "\"" + Json.etag(value) + "\"");
            Http.json(resp, HttpServletResponse.SC_OK, response);
        } catch (ConfigurationException e) {
            Http.error(resp, e);
        }
    }

    private static JsonNode read(HttpServletRequest req, String block, ValidationResult warnings) throws IOException {
        String body = Http.body(req);
        JsonNode node;
        try {
            node = body.isBlank() ? null : Json.readTree(body);
        } catch (JsonProcessingException e) {
            throw new ConfigurationException(400, block + ": the request body is not valid JSON or YAML: " + e.getOriginalMessage());
        }
        if (node == null || !node.isObject()) {
            throw new ConfigurationException(400, block + ": the request body must be a JSON or YAML object");
        }
        if (node.has("indexPath")) {
            ((ObjectNode) node).remove("indexPath");
            warnings.addWarning(block + ".indexPath: ignored, the index lives in the data directory (--data)");
        }
        return node;
    }

    private static <T> T convert(JsonNode node, Class<T> type) throws IOException {
        try {
            return Json.convert(node, type);
        } catch (JsonProcessingException e) {
            throw new ConfigurationException(400, "invalid value: " + e.getOriginalMessage());
        }
    }

    private static void unknown(HttpServletResponse resp, String block) throws IOException {
        Http.error(resp, HttpServletResponse.SC_NOT_FOUND,
                "unknown configuration part '" + block + "', use dataSource, search or fields");
    }
}
