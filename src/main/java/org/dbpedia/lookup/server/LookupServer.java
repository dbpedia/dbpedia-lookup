package org.dbpedia.lookup.server;

import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.EnumSet;

import org.dbpedia.lookup.Main;
import org.dbpedia.lookup.config.ConfigurationDocument;
import org.dbpedia.lookup.config.ConfigurationStore;
import org.dbpedia.lookup.config.LookupConfiguration;
import org.dbpedia.lookup.indexer.LookupIndex;
import org.dbpedia.lookup.indexer.LookupIndexer;
import org.dbpedia.lookup.searcher.LookupSearcher;
import org.eclipse.jetty.server.Server;
import org.eclipse.jetty.server.ServerConnector;
import org.eclipse.jetty.servlet.DefaultServlet;
import org.eclipse.jetty.servlet.FilterHolder;
import org.eclipse.jetty.servlet.ServletContextHandler;
import org.eclipse.jetty.servlet.ServletHolder;
import org.eclipse.jetty.servlet.ServletMapping;
import org.eclipse.jetty.servlets.CrossOriginFilter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import jakarta.servlet.DispatcherType;

/**
 * Builds and runs a Lookup instance: opens the index, loads the configuration (stored with the
 * index, else from the {@code -c} file, else empty), and serves the HTTP API with Jetty.
 */
public class LookupServer {

    private static final Logger logger = LoggerFactory.getLogger(LookupServer.class);

    public static final String ATTRIBUTE_STORE = "lookup.store";

    public static final String ATTRIBUTE_INDEX = "lookup.index";

    public static final String ATTRIBUTE_SEARCHER = "lookup.searcher";

    public static final String ATTRIBUTE_INDEXER = "lookup.indexer";

    public static final String ATTRIBUTE_OPTIONS = "lookup.options";

    public static final String ATTRIBUTE_OPENAPI = "lookup.openapi";

    private final StartupOptions options;

    private ConfigurationStore store;

    private LookupIndex index;

    private Server server;

    private ServletContextHandler context;

    private final List<String> endpoints = new ArrayList<>();

    public LookupServer(StartupOptions options) {
        this.options = options;
    }

    public void start() throws Exception {
        logger.info("DBpedia Lookup " + Main.getVersion());

        ConfigFile file = null;
        if (options.getConfigFile() != null) {
            file = ConfigFile.read(options.getConfigFile());
            if (file.isLegacy()) {
                logger.warn("DEPRECATED: " + options.getConfigFile() + " is a Lookup 1.x config. It is translated "
                        + "(fields without queries, search settings, startup options). Move to the current format "
                        + "with dataSource, search and fields, see doc/server.md.");
            }
            file.applyLegacyOptions(options);
        }

        store = new ConfigurationStore(LookupConfiguration.empty());
        index = new LookupIndex(Paths.get(options.getIndexPath()), options.getMaxBufferedDocs(), store::get);
        logger.info("Index at " + index.getPath());

        ConfigurationDocument stored = index.readStoredConfiguration();
        if (stored != null) {
            store.replace(stored);
            logger.info("Using the configuration stored with the index (" + stored.getFields().size() + " fields)");
            if (file != null) {
                logger.info("Ignoring " + options.getConfigFile() + ": the index already holds a configuration");
            }
        } else if (file != null) {
            store.replace(file.getDocument());
            index.storeConfiguration(store.get());
            logger.info("Using the configuration from " + options.getConfigFile() + " ("
                    + file.getDocument().getFields().size() + " fields)");
        } else {
            logger.info("No configuration yet: no fields and default settings");
        }
        store.addListener(index::storeConfiguration);

        LookupSearcher searcher = new LookupSearcher(index);
        LookupIndexer indexer = new LookupIndexer(index, options.getLogInterval());

        server = new Server(options.getPort());
        context = new ServletContextHandler();
        context.setContextPath("/");
        context.setAttribute(ATTRIBUTE_STORE, store);
        context.setAttribute(ATTRIBUTE_INDEX, index);
        context.setAttribute(ATTRIBUTE_SEARCHER, searcher);
        context.setAttribute(ATTRIBUTE_INDEXER, indexer);
        context.setAttribute(ATTRIBUTE_OPTIONS, options);
        context.setAttribute(ATTRIBUTE_OPENAPI, OpenApiDocument.load(Main.getVersion()));

        FilterHolder cors = context.addFilter(CrossOriginFilter.class, "/*", EnumSet.of(DispatcherType.REQUEST));
        cors.setInitParameter(CrossOriginFilter.ALLOWED_ORIGINS_PARAM, "*");
        cors.setInitParameter(CrossOriginFilter.ACCESS_CONTROL_ALLOW_ORIGIN_HEADER, "*");
        cors.setInitParameter(CrossOriginFilter.ALLOWED_METHODS_PARAM, "GET,POST,PUT,DELETE,HEAD");
        cors.setInitParameter(CrossOriginFilter.ALLOWED_HEADERS_PARAM,
                "X-Requested-With,Content-Type,Accept,Origin,If-None-Match");
        cors.setInitParameter(CrossOriginFilter.EXPOSED_HEADERS_PARAM, "ETag,Location,Link");

        context.addFilter(ServiceDescriptionLinkFilter.class, "/api/*", EnumSet.of(DispatcherType.REQUEST));

        context.addServlet(SwaggerUiServlet.class, SwaggerUiServlet.PATH + "/*");
        api(ApiServlet.class, "/api", List.of(""));
        api(LookupSearcherServlet.class, "/api/search", LookupSearcherServlet.SUBPATHS);
        api(ConfigServlet.class, "/api/config", ConfigServlet.SUBPATHS);
        api(FieldsServlet.class, "/api/config/fields", FieldsServlet.SUBPATHS);
        api(LookupIndexerServlet.class, "/api/index", LookupIndexerServlet.SUBPATHS);

        if (options.getHome() != null) {
            ServletHolder home = new ServletHolder("home", DefaultServlet.class);
            home.setInitParameter("resourceBase", options.getHome());
            home.setInitParameter("dirAllowed", "false");
            context.setWelcomeFiles(new String[] { "index.html" });
            context.addServlet(home, "/");
        } else {
            context.addServlet(RootServlet.class, "/");
        }

        server.setHandler(context);
        server.start();
        logger.info("Listening on port " + getPort());
    }

    public int getPort() {
        return ((ServerConnector) server.getConnectors()[0]).getLocalPort();
    }

    private void api(Class<? extends jakarta.servlet.Servlet> servlet, String path, List<String> subpaths) {
        boolean exact = subpaths.size() == 1 && subpaths.get(0).isEmpty();
        context.addServlet(servlet, exact ? path : path + "/*");
        for (String subpath : subpaths) {
            endpoints.add(path + subpath);
        }
    }

    /** The path specs of all registered servlets, e.g. {@code /api/config/fields/*}. */
    public List<String> getRoutes() {
        List<String> routes = new ArrayList<>();
        for (ServletMapping mapping : context.getServletHandler().getServletMappings()) {
            routes.addAll(Arrays.asList(mapping.getPathSpecs()));
        }
        return routes;
    }

    /** The API endpoints the servlets serve, as path templates, e.g. {@code /api/config/fields/{name}}. */
    public List<String> getEndpoints() {
        return new ArrayList<>(endpoints);
    }

    public ConfigurationStore getStore() {
        return store;
    }

    public LookupIndex getIndex() {
        return index;
    }

    public void join() throws InterruptedException {
        server.join();
    }

    public void stop() throws Exception {
        try {
            if (server != null) {
                server.stop();
            }
        } finally {
            if (index != null) {
                index.close();
            }
        }
    }
}
