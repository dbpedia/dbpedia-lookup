package org.dbpedia.lookup.server;

import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * Options that are set at startup only and cannot be changed over HTTP. A null value means
 * "not given": a value from a 1.x config file may fill it, otherwise the default applies.
 */
public class StartupOptions {

    public static final int DEFAULT_PORT = 8082;

    public static final String DEFAULT_DATA = "./data";

    /** Name of the configuration file in the data directory. */
    public static final String CONFIG_FILE = "config.yml";

    /** Name of the index directory in the data directory. */
    public static final String INDEX_DIRECTORY = "index";

    private Integer port;

    private String dataPath;

    private String indexPath;

    private Integer maxBufferedDocs;

    private Integer logInterval;

    private String formatTemplate;

    private String configFile;

    private String home;

    public int getPort() {
        return port == null ? DEFAULT_PORT : port;
    }

    public StartupOptions setPort(Integer port) {
        this.port = port;
        return this;
    }

    /** The data directory: holds {@code config.yml} and the {@code index} directory. */
    public String getDataPath() {
        return dataPath == null ? DEFAULT_DATA : dataPath;
    }

    public StartupOptions setDataPath(String dataPath) {
        this.dataPath = dataPath;
        return this;
    }

    /** The configuration file, {@code config.yml} in the data directory. */
    public Path getConfigPath() {
        return Paths.get(getDataPath(), CONFIG_FILE);
    }

    /**
     * The index directory: {@code index} in the data directory, unless a Lookup 1.x config file
     * names another one with {@code indexPath}.
     */
    public String getIndexPath() {
        return indexPath == null ? Paths.get(getDataPath(), INDEX_DIRECTORY).toString() : indexPath;
    }

    public boolean hasIndexPath() {
        return indexPath != null;
    }

    /** Only set from the {@code indexPath} of a Lookup 1.x config file; there is no command line option. */
    public StartupOptions setIndexPath(String indexPath) {
        this.indexPath = indexPath;
        return this;
    }

    /** 0 means Lucene's default. */
    public int getMaxBufferedDocs() {
        return maxBufferedDocs == null ? 0 : maxBufferedDocs;
    }

    public boolean hasMaxBufferedDocs() {
        return maxBufferedDocs != null;
    }

    public StartupOptions setMaxBufferedDocs(Integer maxBufferedDocs) {
        this.maxBufferedDocs = maxBufferedDocs;
        return this;
    }

    /** Log every n-th binding of an index run; 0 logs none. */
    public int getLogInterval() {
        return logInterval == null ? 0 : logInterval;
    }

    public boolean hasLogInterval() {
        return logInterval != null;
    }

    public StartupOptions setLogInterval(Integer logInterval) {
        this.logInterval = logInterval;
        return this;
    }

    public String getFormatTemplate() {
        return formatTemplate;
    }

    public StartupOptions setFormatTemplate(String formatTemplate) {
        this.formatTemplate = formatTemplate;
        return this;
    }

    /** The deprecated {@code -c} file, or null. */
    public String getConfigFile() {
        return configFile;
    }

    public StartupOptions setConfigFile(String configFile) {
        this.configFile = configFile;
        return this;
    }

    /** Directory with static files served at /, e.g. a search page; null serves none. */
    public String getHome() {
        return home;
    }

    public StartupOptions setHome(String home) {
        this.home = home;
        return this;
    }
}
