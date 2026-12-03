package org.dbpedia.lookup.server;

import java.util.Map;

import org.dbpedia.lookup.config.ConfigurationStore;
import org.dbpedia.lookup.config.DataSource;
import org.dbpedia.lookup.config.LookupConfiguration;

/**
 * {@code /api/config/dataSources}: where index runs read their data from, by name. A field query
 * names its data source with {@code source}. A change only changes the configuration.
 */
public class DataSourcesServlet extends NamedEntriesServlet<DataSource> {

    private static final long serialVersionUID = 1L;

    @Override
    protected String kind() {
        return "data source";
    }

    @Override
    protected String path() {
        return "/api/config/dataSources";
    }

    @Override
    protected String responseKey() {
        return "dataSource";
    }

    @Override
    protected Class<DataSource> type() {
        return DataSource.class;
    }

    @Override
    protected Map<String, DataSource> all(LookupConfiguration snapshot) {
        return snapshot.getDataSourceMap();
    }

    @Override
    protected DataSource one(LookupConfiguration snapshot, String name) {
        return snapshot.getDataSource(name);
    }

    @Override
    protected ConfigurationStore.Change put(String name, DataSource value) {
        return store.putDataSource(name, value);
    }

    @Override
    protected void delete(String name) {
        store.deleteDataSource(name);
    }
}
