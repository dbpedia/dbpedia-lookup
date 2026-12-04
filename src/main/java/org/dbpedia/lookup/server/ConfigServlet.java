package org.dbpedia.lookup.server;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.dbpedia.lookup.config.ConfigurationException;
import org.dbpedia.lookup.config.ConfigurationStore;
import org.dbpedia.lookup.config.Json;
import org.dbpedia.lookup.config.LookupConfiguration;
import org.dbpedia.lookup.config.SearchSettings;
import org.dbpedia.lookup.config.ValidationResult;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * {@code /api/config}: the whole configuration (the content of {@code config.yml}; PUT replaces
 * it, in JSON or YAML) and the global search settings at {@code /api/config/search}. Data sources
 * and fields live below it, in {@link DataSourcesServlet} and {@link FieldsServlet}. A change
 * only changes the configuration.
 */
public class ConfigServlet extends HttpServlet {

    private static final long serialVersionUID = 1L;

    static final String SEARCH = "search";

    static final String CONFIGURATION = "configuration";

    /** The paths this servlet serves below its mapping. */
    static final List<String> SUBPATHS = List.of("", "/" + SEARCH);

    private ConfigurationStore store;

    @Override
    public void init() throws ServletException {
        store = (ConfigurationStore) getServletContext().getAttribute(LookupServer.ATTRIBUTE_STORE);
    }

    @Override
    protected void doGet(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        String part = Http.segment(req);
        if (part == null) {
            Http.jsonWithETag(resp, HttpServletResponse.SC_OK, store.get());
        } else if (SEARCH.equals(part)) {
            Http.jsonWithETag(resp, HttpServletResponse.SC_OK, store.get().search());
        } else {
            unknown(resp, part);
        }
    }

    @Override
    protected void doPut(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        String part = Http.segment(req);
        if (part == null) {
            putConfiguration(req, resp);
            return;
        }
        if (!SEARCH.equals(part)) {
            unknown(resp, part);
            return;
        }
        try {
            SearchSettings search = Http.readJson(req, SEARCH, SearchSettings.class);
            ValidationResult warnings = new ValidationResult();
            SearchSettings stored = store.atomically(() -> {
                Http.requirePreconditions(req, store.get().search());
                warnings.merge(store.setSearch(search));
                return store.get().search();
            });
            Map<String, Object> response = new LinkedHashMap<>();
            response.put(SEARCH, stored);
            response.put("warnings", warnings.getWarnings());
            resp.setHeader("ETag", "\"" + Json.etag(stored) + "\"");
            Http.json(resp, HttpServletResponse.SC_OK, response);
        } catch (ConfigurationException e) {
            Http.error(resp, e);
        }
    }

    /**
     * Replaces the whole configuration with a JSON or YAML body in the structure of
     * {@code config.yml}. Omitted parts become empty or take their defaults.
     */
    private void putConfiguration(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        try {
            LookupConfiguration configuration = Http.convert(Http.readJsonOrYamlObject(req, CONFIGURATION), CONFIGURATION,
                    LookupConfiguration.class);
            ValidationResult warnings = new ValidationResult();
            LookupConfiguration stored = store.atomically(() -> {
                Http.requirePreconditions(req, store.get());
                warnings.merge(store.replace(configuration));
                return store.get();
            });
            Map<String, Object> response = new LinkedHashMap<>();
            response.put(CONFIGURATION, stored);
            response.put("warnings", warnings.getWarnings());
            resp.setHeader("ETag", "\"" + Json.etag(stored) + "\"");
            Http.json(resp, HttpServletResponse.SC_OK, response);
        } catch (ConfigurationException e) {
            Http.error(resp, e);
        }
    }

    private static void unknown(HttpServletResponse resp, String part) throws IOException {
        Http.error(resp, HttpServletResponse.SC_NOT_FOUND,
                "unknown configuration part '" + part + "', use dataSources, search or fields");
    }
}
