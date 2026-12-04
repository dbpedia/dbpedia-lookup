package org.dbpedia.lookup.server;

import java.io.IOException;
import java.io.StringReader;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.apache.jena.query.Dataset;
import org.apache.jena.query.DatasetFactory;
import org.apache.jena.query.QueryExecution;
import org.apache.jena.query.QueryExecutionFactory;
import org.apache.jena.query.ResultSetFormatter;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFDataMgr;
import org.eclipse.jetty.server.Server;
import org.eclipse.jetty.server.ServerConnector;
import org.eclipse.jetty.servlet.ServletContextHandler;
import org.eclipse.jetty.servlet.ServletHolder;

import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * A minimal SPARQL endpoint for tests: answers SELECT queries over in-memory Turtle data and
 * rejects every query that contains the marker {@code FAIL}, like an endpoint that refuses a
 * query. It records the queries it receives.
 */
public class StubSparqlEndpoint implements AutoCloseable {

    public static final String FAIL_MARKER = "FAIL";

    private final Dataset dataset = DatasetFactory.create();

    private final Server server = new Server(0);

    public final List<String> queries = new CopyOnWriteArrayList<>();

    public StubSparqlEndpoint(String turtle) throws Exception {
        load(turtle);
        ServletContextHandler context = new ServletContextHandler();
        context.addServlet(new ServletHolder(new HttpServlet() {
            private static final long serialVersionUID = 1L;

            @Override
            protected void doGet(HttpServletRequest req, HttpServletResponse resp) throws IOException {
                answer(req.getParameter("query"), resp);
            }

            @Override
            protected void doPost(HttpServletRequest req, HttpServletResponse resp) throws IOException {
                String query = req.getParameter("query");
                if (query == null) {
                    query = new String(req.getInputStream().readAllBytes(), "UTF-8");
                }
                answer(query, resp);
            }
        }), "/sparql");
        server.setHandler(context);
        server.start();
    }

    /** Replaces the data. */
    public synchronized void load(String turtle) {
        dataset.getDefaultModel().removeAll();
        RDFDataMgr.read(dataset.getDefaultModel(), new StringReader(turtle), null, Lang.TURTLE);
    }

    public String url() {
        return "http://localhost:" + ((ServerConnector) server.getConnectors()[0]).getLocalPort() + "/sparql";
    }

    private synchronized void answer(String query, HttpServletResponse resp) throws IOException {
        queries.add(query);
        if (query == null || query.contains(FAIL_MARKER)) {
            resp.setStatus(400);
            resp.setContentType("text/plain");
            resp.getWriter().print("Query rejected by the stub endpoint");
            return;
        }
        try (QueryExecution execution = QueryExecutionFactory.create(query, dataset)) {
            resp.setStatus(200);
            resp.setContentType("application/sparql-results+json");
            ResultSetFormatter.outputAsJSON(resp.getOutputStream(), execution.execSelect());
        }
    }

    @Override
    public void close() throws Exception {
        server.stop();
    }
}
