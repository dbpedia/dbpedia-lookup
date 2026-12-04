package org.dbpedia.lookup.indexer;

import java.io.Closeable;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.Callable;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

import org.apache.lucene.index.IndexWriter;
import org.apache.lucene.index.IndexWriterConfig;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.search.SearcherManager;
import org.apache.lucene.store.FSDirectory;
import org.dbpedia.lookup.config.LookupConfiguration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The Lucene index and everything that has to stay consistent with it: the one index writer,
 * the searchers that read it, and the lock that serializes index operations. The configuration
 * is not stored here but in the configuration file next to the index.
 *
 * <p>
 * Index operations (run, delete, clear, rebuild) run one at a time under {@link #exclusive}.
 * Searches use {@link #acquire()} / {@link #release(IndexSearcher)} and see the state of the last
 * completed operation.
 */
public class LookupIndex implements Closeable {

    private static final Logger logger = LoggerFactory.getLogger(LookupIndex.class);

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
        this.path = path.toAbsolutePath().normalize();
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

    @Override
    public void close() throws IOException {
        searchers.close();
        writer.close();
        directory.close();
        analyzer.close();
    }
}
