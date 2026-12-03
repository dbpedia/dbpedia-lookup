package org.dbpedia.lookup.indexer;

import java.io.Closeable;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

import org.apache.lucene.index.IndexWriter;
import org.apache.lucene.index.IndexWriterConfig;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.search.SearcherManager;
import org.apache.lucene.store.FSDirectory;
import org.dbpedia.lookup.config.ConfigurationDocument;
import org.dbpedia.lookup.config.Json;
import org.dbpedia.lookup.config.LookupConfiguration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The Lucene index and everything that has to stay consistent with it: the one index writer,
 * the searchers that read it, the lock that serializes index operations, and the configuration
 * stored in the commit data.
 *
 * <p>
 * Index operations (run, delete, clear, rebuild) run one at a time under {@link #exclusive}.
 * Searches use {@link #acquire()} / {@link #release(IndexSearcher)} and see the state of the last
 * completed operation.
 */
public class LookupIndex implements Closeable {

    private static final Logger logger = LoggerFactory.getLogger(LookupIndex.class);

    /** Key of the configuration in the Lucene commit data. */
    public static final String COMMIT_KEY_CONFIGURATION = "lookup.configuration";

    /** Format version of the stored configuration. */
    public static final String COMMIT_KEY_FORMAT = "lookup.configuration.format";

    private static final String FORMAT_VERSION = "1";

    private final Path path;

    private final FSDirectory directory;

    private final IndexWriter writer;

    private final SearcherManager searchers;

    private final ReentrantLock lock = new ReentrantLock(true);

    private final ThreadLocal<LookupConfiguration> operationConfiguration = new ThreadLocal<>();

    private final FieldAnalyzer analyzer;

    /**
     * Opens (or creates) the index at {@code path}.
     *
     * @param maxBufferedDocs flush after this many buffered documents; 0 keeps Lucene's default
     * @param current         supplies the current configuration, used outside index operations
     */
    public LookupIndex(Path path, int maxBufferedDocs, Supplier<LookupConfiguration> current) throws IOException {
        this.path = path.toAbsolutePath();
        Files.createDirectories(this.path);
        this.directory = FSDirectory.open(this.path);

        this.analyzer = new FieldAnalyzer(() -> {
            LookupConfiguration pinned = operationConfiguration.get();
            return pinned != null ? pinned : current.get();
        });

        IndexWriterConfig config = new IndexWriterConfig(analyzer);
        config.setOpenMode(IndexWriterConfig.OpenMode.CREATE_OR_APPEND);
        if (maxBufferedDocs > 0) {
            config.setMaxBufferedDocs(maxBufferedDocs);
        }
        this.writer = new IndexWriter(directory, config);
        this.searchers = new SearcherManager(writer, true, false, null);
    }

    public Path getPath() {
        return path;
    }

    /** The index writer. Only use it inside {@link #exclusive}. */
    public IndexWriter getWriter() {
        return writer;
    }

    /** The configuration of the running operation on this thread, or null outside an operation. */
    public LookupConfiguration getOperationConfiguration() {
        return operationConfiguration.get();
    }

    /**
     * Runs an index operation alone: waits for other operations, pins {@code configuration} for
     * the analyzer, and afterwards commits and refreshes the searchers so the next search sees
     * the result.
     */
    public <T> T exclusive(LookupConfiguration configuration, Callable<T> operation) throws Exception {
        lock.lock();
        operationConfiguration.set(configuration);
        try {
            return operation.call();
        } finally {
            // Also after a failure: the writer cannot drop uncommitted changes without closing,
            // so commit them now rather than let a later commit pick them up unnoticed
            try {
                commit();
            } finally {
                operationConfiguration.remove();
                searchers.maybeRefreshBlocking();
                lock.unlock();
            }
        }
    }

    private void commit() throws IOException {
        writer.commit();
    }

    public IndexSearcher acquire() throws IOException {
        return searchers.acquire();
    }

    public void release(IndexSearcher searcher) {
        try {
            searchers.release(searcher);
        } catch (IOException e) {
            logger.warn("Failed to release a searcher", e);
        }
    }

    /** Makes the searchers see the latest written state. */
    public void refresh() throws IOException {
        searchers.maybeRefreshBlocking();
    }

    /** The configuration stored with the last commit, or null if there is none. */
    public ConfigurationDocument readStoredConfiguration() throws IOException {
        Iterable<Map.Entry<String, String>> data = writer.getLiveCommitData();
        if (data == null) {
            return null;
        }
        for (Map.Entry<String, String> entry : data) {
            if (COMMIT_KEY_CONFIGURATION.equals(entry.getKey())) {
                return Json.readYaml(entry.getValue(), ConfigurationDocument.class);
            }
        }
        return null;
    }

    /**
     * Stores the configuration with the index. If no index operation is running it is committed
     * right away; otherwise the running operation's final commit stores it.
     */
    public synchronized void storeConfiguration(LookupConfiguration configuration) {
        Map<String, String> data = new HashMap<>();
        data.put(COMMIT_KEY_CONFIGURATION, Json.canonical(configuration.toDocument()));
        data.put(COMMIT_KEY_FORMAT, FORMAT_VERSION);
        writer.setLiveCommitData(data.entrySet(), true);

        if (lock.tryLock()) {
            try {
                commit();
            } catch (IOException e) {
                logger.error("Failed to store the configuration with the index", e);
            } finally {
                lock.unlock();
            }
        } else {
            logger.info("An index operation is running; the configuration is stored with its final commit");
        }
    }

    @Override
    public void close() throws IOException {
        searchers.close();
        writer.close();
        directory.close();
        analyzer.close();
    }
}
