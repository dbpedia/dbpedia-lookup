package org.dbpedia.lookup.server;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.dbpedia.lookup.config.ConfigurationException;
import org.dbpedia.lookup.config.ConfigurationStore;
import org.dbpedia.lookup.config.LookupConfiguration;
import org.dbpedia.lookup.indexer.LookupIndexer;
import org.dbpedia.lookup.indexer.RunReport;
import org.eclipse.jetty.server.Request;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import jakarta.servlet.MultipartConfigElement;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.Part;

/**
 * {@code /api/index}: index runs ({@code run}, {@code rebuild}) and removing documents
 * ({@code delete}, {@code clear}). Parameters ({@code values}, {@code fields}) come as
 * multipart or URL-encoded form fields or as query parameters; each may be comma-separated or
 * repeated. The configuration is never part of the request.
 */
public class LookupIndexerServlet extends HttpServlet {

    private static final long serialVersionUID = 1L;

    private static final Logger logger = LoggerFactory.getLogger(LookupIndexerServlet.class);

    static final String VALUES = "values";

    static final String FIELDS = "fields";

    static final String CONFIG = "config";

    static final List<String> OPERATIONS = List.of("run", "rebuild", "delete", "clear");

    /** The paths this servlet serves below its mapping. */
    static final List<String> SUBPATHS = OPERATIONS.stream().map(o -> "/" + o).collect(Collectors.toList());

    private static final MultipartConfigElement MULTIPART = new MultipartConfigElement(
            System.getProperty("java.io.tmpdir"), 16 * 1024 * 1024, 32 * 1024 * 1024, 1024 * 1024);

    private ConfigurationStore store;

    private LookupIndexer indexer;

    @Override
    public void init() throws ServletException {
        store = (ConfigurationStore) getServletContext().getAttribute(LookupServer.ATTRIBUTE_STORE);
        indexer = (LookupIndexer) getServletContext().getAttribute(LookupServer.ATTRIBUTE_INDEXER);
    }

    @Override
    protected void doPost(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        String operation = Http.segment(req);
        if (operation == null || !OPERATIONS.contains(operation)) {
            Http.error(resp, HttpServletResponse.SC_NOT_FOUND,
                    "unknown index operation, use POST /api/index/run, /rebuild, /delete or /clear");
            return;
        }
        // The configuration active when the request arrives, also if it changes while waiting
        LookupConfiguration snapshot = store.get();
        try {
            Map<String, List<String>> params = parameters(req);
            if (params.containsKey(CONFIG)) {
                throw new ConfigurationException(400, "config: index requests no longer carry a configuration; "
                        + "define fields with PUT /api/config/fields/{name} and data sources with PUT /api/config/dataSources/{name}");
            }
            List<String> values = params.getOrDefault(VALUES, List.of());
            List<String> fields = params.getOrDefault(FIELDS, List.of());

            switch (operation) {
                case "run":
                    report(resp, indexer.run(snapshot, values, fields));
                    break;
                case "rebuild":
                    report(resp, indexer.rebuild(snapshot));
                    break;
                case "delete":
                    deleted(resp, indexer.delete(snapshot, values));
                    break;
                default:
                    deleted(resp, indexer.clear(snapshot));
                    break;
            }
        } catch (ConfigurationException e) {
            Http.error(resp, e);
        } catch (Exception e) {
            logger.error("Index " + operation + " failed", e);
            Http.error(resp, HttpServletResponse.SC_INTERNAL_SERVER_ERROR, "index " + operation + " failed: " + e.getMessage());
        }
    }

    @Override
    protected void doGet(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        resp.setHeader("Allow", "POST");
        Http.error(resp, HttpServletResponse.SC_METHOD_NOT_ALLOWED, "index operations use POST");
    }

    private static void report(HttpServletResponse resp, RunReport report) throws IOException {
        Http.json(resp, HttpServletResponse.SC_OK, report);
    }

    private static void deleted(HttpServletResponse resp, int count) throws IOException {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", RunReport.SUCCESS);
        body.put("documents", Map.of("deleted", count));
        Http.json(resp, HttpServletResponse.SC_OK, body);
    }

    /** Collects parameters from multipart parts, the form body and the query string. */
    static Map<String, List<String>> parameters(HttpServletRequest req) throws IOException {
        Map<String, List<String>> result = new LinkedHashMap<>();
        String contentType = req.getContentType();
        if (contentType != null && contentType.toLowerCase().startsWith("multipart/form-data")) {
            req.setAttribute(Request.__MULTIPART_CONFIG_ELEMENT, MULTIPART);
            try {
                for (Part part : req.getParts()) {
                    String value = new String(part.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
                    add(result, part.getName(), value);
                }
            } catch (ServletException | IllegalStateException e) {
                throw new ConfigurationException(400, "the multipart body cannot be read: " + e.getMessage());
            }
        }
        for (Map.Entry<String, String[]> entry : req.getParameterMap().entrySet()) {
            for (String value : entry.getValue()) {
                add(result, entry.getKey(), value);
            }
        }
        return result;
    }

    private static void add(Map<String, List<String>> result, String name, String value) {
        List<String> list = result.computeIfAbsent(name, k -> new ArrayList<>());
        if (CONFIG.equals(name)) {
            list.add(value);
            return;
        }
        for (String item : value.split(",")) {
            String trimmed = item.trim();
            if (!trimmed.isEmpty() && !list.contains(trimmed)) {
                list.add(trimmed);
            }
        }
    }
}
