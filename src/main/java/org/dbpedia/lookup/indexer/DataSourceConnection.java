package org.dbpedia.lookup.indexer;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;

import org.apache.jena.query.Dataset;
import org.apache.jena.query.DatasetFactory;
import org.apache.jena.query.QueryExecution;
import org.apache.jena.query.QueryExecutionFactory;
import org.apache.jena.query.ReadWrite;
import org.apache.jena.query.ResultSet;
import org.apache.jena.riot.RDFDataMgr;
import org.apache.jena.sparql.core.DatasetGraph;
import org.apache.jena.system.Txn;
import org.apache.jena.tdb2.DatabaseMgr;
import org.apache.jena.tdb2.loader.DataLoader;
import org.apache.jena.tdb2.loader.LoaderFactory;
import org.apache.jena.tdb2.loader.base.MonitorOutput;
import org.dbpedia.lookup.DatabusUtils;
import org.dbpedia.lookup.RDFFileFilter;
import org.dbpedia.lookup.config.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Runs SELECT queries against the configured data source. One connection serves one index run:
 * modes that load files ({@code memory}, {@code tdb_build}) load them when the connection opens.
 */
abstract class DataSourceConnection implements AutoCloseable {

    private static final Logger logger = LoggerFactory.getLogger(DataSourceConnection.class);

    /** Runs the query and hands the result set to the consumer while it is open. */
    abstract void select(String query, Consumer<ResultSet> consumer);

    @Override
    public void close() {
    }

    static DataSourceConnection open(DataSource source) {
        switch (source.getMode()) {
            case DataSource.MODE_SPARQL:
                return new Sparql(source.getSparqlEndpoint());
            case DataSource.MODE_TDB:
                return new Local(DatasetFactory.wrap(DatabaseMgr.connectDatasetGraph(source.getTdbPath())), true);
            case DataSource.MODE_TDB_BUILD:
                return new Local(DatasetFactory.wrap(build(source)), true);
            case DataSource.MODE_MEMORY:
                return new Local(memory(source), false);
            default:
                throw new IllegalArgumentException("unknown data source mode " + source.getMode());
        }
    }

    private static final class Sparql extends DataSourceConnection {
        private final String endpoint;

        Sparql(String endpoint) {
            this.endpoint = endpoint;
        }

        @Override
        void select(String query, Consumer<ResultSet> consumer) {
            try (QueryExecution execution = QueryExecutionFactory.sparqlService(endpoint, query)) {
                consumer.accept(execution.execSelect());
            }
        }
    }

    private static final class Local extends DataSourceConnection {
        private final Dataset dataset;

        private final boolean transactional;

        Local(Dataset dataset, boolean transactional) {
            this.dataset = dataset;
            this.transactional = transactional;
        }

        @Override
        void select(String query, Consumer<ResultSet> consumer) {
            Runnable run = () -> {
                try (QueryExecution execution = QueryExecutionFactory.create(query, dataset)) {
                    consumer.accept(execution.execSelect());
                }
            };
            if (transactional) {
                Txn.executeRead(dataset, run);
            } else {
                run.run();
            }
        }
    }

    private static Dataset memory(DataSource source) {
        Dataset dataset = DatasetFactory.create();
        for (File file : files(source)) {
            logger.info("Loading " + file.getPath());
            RDFDataMgr.read(dataset, file.getPath());
        }
        return dataset;
    }

    private static DatasetGraph build(DataSource source) {
        DatasetGraph graph = DatabaseMgr.connectDatasetGraph(source.getTdbPath());
        graph.begin(ReadWrite.WRITE);
        graph.clear();
        graph.commit();
        graph.end();

        DataLoader loader = LoaderFactory.parallelLoader(graph, new MonitorOutput() {
            @Override
            public void print(String fmt, Object... args) {
                logger.info(String.format(fmt, args));
            }
        });
        for (File file : files(source)) {
            logger.info("Loading " + file.getPath() + " into " + source.getTdbPath());
            loader.startBulk();
            try {
                loader.load(file.getPath());
                loader.finishBulk();
            } catch (RuntimeException e) {
                loader.finishException(e);
                throw e;
            }
        }
        return graph;
    }

    /** The RDF files of a data source: the Databus collection's files, or those at dataPath. */
    static List<File> files(DataSource source) {
        if (source.getCollectionUri() != null) {
            return Arrays.asList(DatabusUtils.loadDatabusFiles(source.getCollectionUri(), logger));
        }
        File data = new File(source.getDataPath());
        if (!data.exists()) {
            throw new IllegalStateException("dataPath " + source.getDataPath() + " does not exist");
        }
        if (data.isDirectory()) {
            File[] found = data.listFiles(new RDFFileFilter());
            List<File> files = new ArrayList<>(found == null ? List.of() : Arrays.asList(found));
            files.sort(null);
            return files;
        }
        return new RDFFileFilter().accept(data) ? List.of(data) : List.of();
    }
}
