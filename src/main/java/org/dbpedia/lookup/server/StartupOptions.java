package org.dbpedia.lookup.server;

/**
 * Options that are set at startup only and cannot be changed over HTTP. A null value means
 * "not given": a value from a 1.x config file may fill it, otherwise the default applies.
 */
public class StartupOptions {

    public static final int DEFAULT_PORT = 8082;

    public static final String DEFAULT_INDEX = "./index";

    private Integer port;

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

    public String getIndexPath() {
        return indexPath == null ? DEFAULT_INDEX : indexPath;
    }

    public boolean hasIndexPath() {
        return indexPath != null;
    }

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
