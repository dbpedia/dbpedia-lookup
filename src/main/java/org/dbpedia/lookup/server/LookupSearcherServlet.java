package org.dbpedia.lookup.server;

import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.HashMap;
import java.util.List;

import javax.xml.transform.Result;
import javax.xml.transform.Source;
import javax.xml.transform.Templates;
import javax.xml.transform.TransformerConfigurationException;
import javax.xml.transform.TransformerException;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.stream.StreamResult;
import javax.xml.transform.stream.StreamSource;

import org.dbpedia.lookup.RequestUtils;
import org.dbpedia.lookup.config.ConfigurationStore;
import org.dbpedia.lookup.config.FieldDefinition;
import org.dbpedia.lookup.config.LookupConfiguration;
import org.dbpedia.lookup.config.LookupField;
import org.dbpedia.lookup.config.QuerySettings;
import org.dbpedia.lookup.config.SearchSettings;
import org.dbpedia.lookup.searcher.LookupSearcher;
import org.json.JSONObject;
import org.json.XML;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * {@code /api/search}: translates a request into a Lucene query over the defined fields. Each
 * request uses one configuration snapshot from start to end.
 */
public class LookupSearcherServlet extends HttpServlet {

    private static final long serialVersionUID = 102831973239L;

    public static final String PATH_REFRESH = "/refresh";

    /** The paths this servlet serves below its mapping. */
    static final List<String> SUBPATHS = List.of("", PATH_REFRESH);

    public static final String QUERY_SUFFIX_WEIGHT = "Weight";

    public static final String QUERY_SUFFIX_REQUIRED = "Required";

    public static final String QUERY_SUFFIX_EXACT = "Exact";

    public static final String QUERY_SUFFIX_TYPE = "Type";

    public static final String QUERY_SUFFIX_TOKENIZE = "Tokenize";

    public static final String QUERY_SUFFIX_HIGHLIGHT = "Highlight";

    public static final String QUERY_SUFFIX_ALLOW_PARTIAL_MATCH = "AllowPartialMatch";

    private static final String[] PARAM_QUERY = { "QueryString", "query" };

    private static final String PARAM_JOIN = "join";

    private static final Logger logger = LoggerFactory.getLogger(LookupSearcherServlet.class);

    private LookupSearcher searcher;

    private ConfigurationStore store;

    private Templates formatTemplate;

    @Override
    public void init() throws ServletException {
        searcher = (LookupSearcher) getServletContext().getAttribute(LookupServer.ATTRIBUTE_SEARCHER);
        store = (ConfigurationStore) getServletContext().getAttribute(LookupServer.ATTRIBUTE_STORE);
        StartupOptions options = (StartupOptions) getServletContext().getAttribute(LookupServer.ATTRIBUTE_OPTIONS);

        if (options != null && options.getFormatTemplate() != null) {
            try {
                TransformerFactory transformerFactory = new net.sf.saxon.TransformerFactoryImpl();
                formatTemplate = transformerFactory.newTemplates(
                        new StreamSource(new FileInputStream(options.getFormatTemplate())));
            } catch (TransformerConfigurationException | FileNotFoundException e) {
                throw new ServletException("Could not load the format template " + options.getFormatTemplate(), e);
            }
        }
    }

    @Override
    protected void doGet(HttpServletRequest req, HttpServletResponse resp) throws ServletException, IOException {
        if (PATH_REFRESH.equals(req.getPathInfo())) {
            resp.setHeader("Allow", "POST");
            Http.error(resp, HttpServletResponse.SC_METHOD_NOT_ALLOWED, "refresh uses POST");
            return;
        }
        if (Http.segment(req) != null) {
            Http.error(resp, HttpServletResponse.SC_NOT_FOUND, "unknown path " + req.getRequestURI());
            return;
        }
        doPostOrGet(req, resp);
    }

    @Override
    protected void doPost(HttpServletRequest req, HttpServletResponse resp) throws ServletException, IOException {
        if (PATH_REFRESH.equals(req.getPathInfo())) {
            searcher.refresh();
            resp.setStatus(HttpServletResponse.SC_NO_CONTENT);
            return;
        }
        if (Http.segment(req) != null) {
            Http.error(resp, HttpServletResponse.SC_NOT_FOUND, "unknown path " + req.getRequestURI());
            return;
        }
        doPostOrGet(req, resp);
    }

    private void doPostOrGet(HttpServletRequest req, HttpServletResponse resp) throws ServletException, IOException {

        LookupConfiguration snapshot = store.get();

        String query = RequestUtils.getStringParameter(req, PARAM_QUERY, null);
        String join = RequestUtils.getStringParameter(req, PARAM_JOIN, null);

        QuerySettings settings = new QuerySettings(snapshot.getSearch());
        settings.parse(req);

        HashMap<LookupField, String> queryMap = createQueryMap(snapshot, req, query);

        logger.info("Search; " + req.getQueryString());

        JSONObject result;
        try {
            result = searcher.search(settings, queryMap, join);
        } catch (Exception e) {
            Http.error(resp, HttpServletResponse.SC_BAD_REQUEST, e.getMessage());
            return;
        }

        if (result == null) {
            throw new ServletException("The search failed.");
        }

        if (settings.getFormat().equalsIgnoreCase(SearchSettings.FORMAT_XML)) {
            resp.setCharacterEncoding("UTF-8");
            resp.setContentType("application/xml");
            try (PrintWriter out = resp.getWriter()) {
                out.print(formatXml(result));
            } catch (TransformerException e) {
                throw new IOException(e.getMessage());
            }
        } else {
            resp.setCharacterEncoding("UTF-8");
            resp.setContentType("application/json");
            try (PrintWriter out = resp.getWriter()) {
                out.println(result.toString());
            }
        }
    }

    private String formatXml(JSONObject result) throws TransformerException {

        String generatedXml = "<results>" + XML.toString(result) + "</results>";

        if (formatTemplate == null) {
            return generatedXml;
        }

        StringWriter writer = new StringWriter();
        Source source = new StreamSource(new java.io.StringReader(generatedXml));
        Result target = new StreamResult(writer);
        formatTemplate.newTransformer().transform(source, target);
        return writer.toString();
    }

    /**
     * Maps each defined field that the request searches to its search value. Each field is a
     * per-request copy of its definition with the request's overrides applied.
     */
    private HashMap<LookupField, String> createQueryMap(LookupConfiguration snapshot, HttpServletRequest req,
            String query) {

        HashMap<LookupField, String> result = new HashMap<>();

        for (FieldDefinition definition : snapshot.getFields()) {
            LookupField queryField = LookupField.from(definition);
            String fieldRequired = req.getParameter(queryField.getName() + QUERY_SUFFIX_REQUIRED);
            if (fieldRequired != null) {
                queryField.setRequired(Boolean.parseBoolean(fieldRequired));
            }
            String fieldType = req.getParameter(queryField.getName() + QUERY_SUFFIX_TYPE);
            if (fieldType != null) {
                queryField.setType(fieldType);
            }
            String fieldExact = req.getParameter(queryField.getName() + QUERY_SUFFIX_EXACT);
            if (fieldExact != null) {
                queryField.setExact(Boolean.parseBoolean(fieldExact));
            }
            String fieldTokenize = req.getParameter(queryField.getName() + QUERY_SUFFIX_TOKENIZE);
            if (fieldTokenize != null) {
                queryField.setTokenize(Boolean.parseBoolean(fieldTokenize));
            }
            String fieldHighlight = req.getParameter(queryField.getName() + QUERY_SUFFIX_HIGHLIGHT);
            if (fieldHighlight != null) {
                queryField.setHighlight(Boolean.parseBoolean(fieldHighlight));
            }
            String fieldAllowPartialMatch = req.getParameter(queryField.getName() + QUERY_SUFFIX_ALLOW_PARTIAL_MATCH);
            if (fieldAllowPartialMatch != null) {
                queryField.setAllowPartialMatch(Boolean.parseBoolean(fieldAllowPartialMatch));
            }
            String fieldWeight = req.getParameter(queryField.getName() + QUERY_SUFFIX_WEIGHT);
            if (fieldWeight != null) {
                try {
                    queryField.setWeight(Float.parseFloat(fieldWeight));
                } catch (NumberFormatException e) {
                    /* Ignore */
                }
            }
            if (query != null && queryField.isQueryByDefault()) {
                result.put(queryField, query);
            }
            String fieldQuery = req.getParameter(queryField.getName());
            if (fieldQuery != null) {
                result.put(queryField, fieldQuery);
            }
            if (queryField.getAliases() != null) {
                for (String alias : queryField.getAliases()) {
                    String aliasQuery = req.getParameter(alias);
                    if (aliasQuery != null) {
                        result.put(queryField, aliasQuery);
                        break;
                    }
                }
            }
        }

        return result;
    }
}
