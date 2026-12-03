package org.dbpedia.lookup.indexer;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.jena.query.QueryException;
import org.apache.jena.query.QuerySolution;
import org.apache.jena.query.ResultSet;
import org.apache.jena.rdf.model.RDFNode;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.search.TermQuery;
import org.dbpedia.lookup.config.ConfigurationException;
import org.dbpedia.lookup.config.FieldDefinition;
import org.dbpedia.lookup.config.FieldQuery;
import org.dbpedia.lookup.config.LookupConfiguration;
import org.dbpedia.lookup.config.Queries;
import org.dbpedia.lookup.config.ValidationResult;
import org.dbpedia.lookup.config.Json;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Fills the index from the field definitions. Each run uses the configuration snapshot it is
 * given (the one active when the request arrived) and runs alone under the index lock.
 */
public class LookupIndexer {

    private static final Logger logger = LoggerFactory.getLogger(LookupIndexer.class);

    private final LookupIndex index;

    private final int logInterval;

    /**
     * @param logInterval log every n-th binding; 0 logs none
     */
    public LookupIndexer(LookupIndex index, int logInterval) {
        this.index = index;
        this.logInterval = logInterval;
    }

    /**
     * Runs the queries of the fields (all fields if {@code fields} is empty), restricted to the
     * documents in {@code values} if it is not empty.
     *
     * @throws ConfigurationException 400 for unknown fields, invalid values or a named field with
     *                                a query that cannot be restricted; 409 without a data source
     */
    public RunReport run(LookupConfiguration configuration, List<String> values, List<String> fields) throws Exception {
        List<String> documentIds = values == null ? List.of() : values;
        List<String> fieldNames = fields == null ? List.of() : fields;
        validate(configuration, documentIds, fieldNames);

        boolean restricted = !documentIds.isEmpty();
        boolean named = !fieldNames.isEmpty();
        if (!restricted && !named) {
            return rebuild(configuration);
        }

        RunReport report = new RunReport();
        List<FieldDefinition> targets = new ArrayList<>();
        Set<String> strip = new LinkedHashSet<>();
        for (FieldDefinition field : named ? select(configuration, fieldNames) : configuration.getFields()) {
            targets.add(field);
            // Fields without queries are only emptied when named; fields with a query that
            // cannot be restricted keep their values in a run with values
            boolean refilled = !field.getQueries().isEmpty()
                    && (!restricted || field.getQueries().stream().allMatch(q -> Queries.hasPlaceholder(q.getQuery())));
            if (named || refilled) {
                strip.add(field.getName());
            }
        }

        return index.exclusive(configuration, () -> {
            long start = System.currentTimeMillis();
            try (DocumentSession session = new DocumentSession(index.getWriter(), configuration, strip)) {
                if (restricted) {
                    session.touch(documentIds);
                } else {
                    session.stripAll();
                }
                fill(configuration, targets, restricted ? documentIds : null, session, report);
                session.flush();
                report.getDocuments().set(session.getWritten(), session.getDeleted());
                warnInvalid(session, report);
            }
            report.setDurationMs(System.currentTimeMillis() - start);
            log("run", report);
            return report;
        });
    }

    /** Removes all documents and runs the queries of all fields without restriction. */
    public RunReport rebuild(LookupConfiguration configuration) throws Exception {
        requireDataSource(configuration);
        RunReport report = new RunReport();
        return index.exclusive(configuration, () -> {
            long start = System.currentTimeMillis();
            int before = index.getWriter().getDocStats().numDocs;
            index.getWriter().deleteAll();
            try (DocumentSession session = new DocumentSession(index.getWriter(), configuration, Set.of())) {
                fill(configuration, configuration.getFields(), null, session, report);
                session.flush();
                report.getDocuments().set(session.getWritten(), Math.max(0, before - session.getWritten()));
                warnInvalid(session, report);
            }
            report.setDurationMs(System.currentTimeMillis() - start);
            log("rebuild", report);
            return report;
        });
    }

    /** Removes the documents with these URIs; returns how many existed. */
    public int delete(LookupConfiguration configuration, List<String> values) throws Exception {
        if (values == null || values.isEmpty()) {
            throw new ConfigurationException(400, "values: name the documents to delete");
        }
        return index.exclusive(configuration, () -> {
            int deleted = 0;
            IndexSearcher searcher = index.acquire();
            try {
                for (String value : new LinkedHashSet<>(values)) {
                    deleted += searcher.count(new TermQuery(DocumentSession.idTerm(value)));
                }
            } finally {
                index.release(searcher);
            }
            for (String value : values) {
                index.getWriter().deleteDocuments(DocumentSession.idTerm(value));
            }
            logger.info("Deleted " + deleted + " documents");
            return deleted;
        });
    }

    /** Removes all documents; returns how many there were. */
    public int clear(LookupConfiguration configuration) throws Exception {
        return index.exclusive(configuration, () -> {
            int deleted = index.getWriter().getDocStats().numDocs;
            index.getWriter().deleteAll();
            logger.info("Cleared the index (" + deleted + " documents)");
            return deleted;
        });
    }

    private void fill(LookupConfiguration configuration, List<FieldDefinition> fields, List<String> values,
            DocumentSession session, RunReport report) {
        List<FieldDefinition> runnable = new ArrayList<>();
        for (FieldDefinition field : fields) {
            if (!field.getQueries().isEmpty()) {
                runnable.add(field);
            }
        }
        if (runnable.isEmpty()) {
            for (FieldDefinition field : fields) {
                report.addField(field.getName());
            }
            return;
        }

        // Each data source is opened once per run, when its first query needs it
        Map<String, DataSourceConnection> connections = new HashMap<>();
        Map<String, String> openErrors = new HashMap<>();
        try {
            for (FieldDefinition field : fields) {
                RunReport.FieldReport fieldReport = report.addField(field.getName());
                List<FieldQuery> queries = field.getQueries();
                for (int i = 0; i < queries.size(); i++) {
                    FieldQuery fieldQuery = queries.get(i);
                    String source = configuration.resolveSource(fieldQuery);
                    RunReport.QueryReport queryReport = fieldReport.addQuery(i, source);
                    String query = fieldQuery.getQuery();
                    if (values != null && !Queries.hasPlaceholder(query)) {
                        queryReport.skip();
                        report.addWarning(field.getName() + "[" + i + "]: skipped, the query has no "
                                + Queries.PLACEHOLDER + " and cannot be restricted to the run's documents; "
                                + "the field keeps its values in those documents");
                        continue;
                    }
                    if (source == null) {
                        queryReport.finish(0, 0, "no data source for this query");
                        continue;
                    }
                    DataSourceConnection connection = connect(configuration, source, connections, openErrors);
                    if (connection == null) {
                        queryReport.finish(0, 0, openErrors.get(source));
                        continue;
                    }
                    runQuery(connection, field, i, Queries.expand(query, values), session, queryReport);
                }
            }
        } finally {
            for (DataSourceConnection connection : connections.values()) {
                connection.close();
            }
        }
    }

    private static DataSourceConnection connect(LookupConfiguration configuration, String source,
            Map<String, DataSourceConnection> connections, Map<String, String> openErrors) {
        if (connections.containsKey(source)) {
            return connections.get(source);
        }
        if (openErrors.containsKey(source)) {
            return null;
        }
        try {
            DataSourceConnection connection = DataSourceConnection.open(configuration.getDataSource(source));
            connections.put(source, connection);
            return connection;
        } catch (RuntimeException e) {
            logger.error("Failed to open the data source " + source, e);
            openErrors.put(source, "data source " + source + ": " + message(e));
            return null;
        }
    }

    private void runQuery(DataSourceConnection connection, FieldDefinition field, int position, String query,
            DocumentSession session, RunReport.QueryReport report) {
        String name = field.getName();
        String type = field.getType();
        logger.info("Indexing " + name + "[" + position + "]");
        long start = System.currentTimeMillis();
        long[] bindings = { 0 };
        String error = null;
        try {
            connection.select(query, results -> consume(results, name, type, session, bindings));
        } catch (RuntimeException e) {
            error = message(e);
            logger.error("Query " + name + "[" + position + "] failed: " + error);
        }
        long duration = System.currentTimeMillis() - start;
        report.finish(bindings[0], duration, error);
        logger.info(name + "[" + position + "]: " + bindings[0] + " bindings in " + duration + " ms");
    }

    private void consume(ResultSet results, String field, String type, DocumentSession session, long[] bindings) {
        List<String> vars = results.getResultVars();
        String keyVar = vars.get(0);
        String valueVar = vars.get(1);
        while (results.hasNext()) {
            QuerySolution solution = results.next();
            RDFNode key = solution.get(keyVar);
            RDFNode value = solution.get(valueVar);
            if (key == null || value == null) {
                continue;
            }
            String id = key.isLiteral() ? key.asLiteral().getLexicalForm() : key.toString();
            String text = value.isLiteral() ? value.asLiteral().getLexicalForm() : value.toString();
            try {
                session.add(id, field, type, text);
            } catch (IOException e) {
                throw new IllegalStateException("failed to write to the index: " + e.getMessage(), e);
            }
            bindings[0]++;
            if (logInterval > 0 && bindings[0] % logInterval == 0) {
                logger.info("Binding " + bindings[0] + ": [" + id + "] -> \"" + text + "\"");
            }
        }
    }

    private static void validate(LookupConfiguration configuration, List<String> values, List<String> fields) {
        ValidationResult result = new ValidationResult();
        for (String name : fields) {
            if (!configuration.hasField(name)) {
                result.addError("fields: unknown field '" + name + "'");
            }
        }
        for (String value : values) {
            if (!Queries.isValidValue(value)) {
                result.addError("values: '" + value + "' is not an absolute IRI");
            }
        }
        if (!values.isEmpty()) {
            for (String name : fields) {
                FieldDefinition field = configuration.getField(name);
                if (field == null) {
                    continue;
                }
                for (int i = 0; i < field.getQueries().size(); i++) {
                    if (!Queries.hasPlaceholder(field.getQueries().get(i).getQuery())) {
                        result.addError(name + "[" + i + "]: the query has no " + Queries.PLACEHOLDER
                                + ", so it cannot be restricted to values; run the field without values");
                    }
                }
            }
        }
        if (!result.isValid()) {
            throw new ConfigurationException(400, result);
        }
        requireDataSource(configuration);
    }

    private static void requireDataSource(LookupConfiguration configuration) {
        if (!configuration.hasDataSources()) {
            throw new ConfigurationException(409,
                    "no data source is configured, add one with PUT /api/config/dataSources/{name}");
        }
    }

    private static List<FieldDefinition> select(LookupConfiguration configuration, List<String> names) {
        List<FieldDefinition> fields = new ArrayList<>();
        for (String name : new LinkedHashSet<>(names)) {
            fields.add(configuration.getField(name));
        }
        return fields;
    }

    private static void warnInvalid(DocumentSession session, RunReport report) {
        if (session.getInvalidValues() > 0) {
            report.addWarning(session.getInvalidValues() + " values did not fit their field's type and were skipped");
        }
    }

    private static void log(String operation, RunReport report) {
        logger.info("Index " + operation + " finished: " + Json.writeJson(report).replaceAll("\\s+", " "));
    }

    private static String message(Throwable e) {
        Throwable cause = e;
        while (cause.getCause() != null && cause.getMessage() == null) {
            cause = cause.getCause();
        }
        String message = cause.getMessage();
        if (cause instanceof QueryException || message == null) {
            return cause.getClass().getSimpleName() + (message == null ? "" : ": " + message);
        }
        return message;
    }
}
