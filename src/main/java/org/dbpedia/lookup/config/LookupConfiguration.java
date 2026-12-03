package org.dbpedia.lookup.config;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * An immutable snapshot of the whole configuration: data sources, search settings and fields.
 * Changes create a new snapshot; readers keep using the one they took. Data sources and fields
 * keep the order in which they were defined.
 */
public final class LookupConfiguration {

    private final Map<String, DataSource> dataSources;

    private final SearchSettings search;

    private final Map<String, FieldDefinition> fields;

    private LookupConfiguration(Map<String, DataSource> dataSources, SearchSettings search,
            Map<String, FieldDefinition> fields) {
        this.dataSources = Collections.unmodifiableMap(dataSources);
        this.search = search;
        this.fields = Collections.unmodifiableMap(fields);
    }

    public static LookupConfiguration empty() {
        return new LookupConfiguration(new LinkedHashMap<>(), new SearchSettings(), new LinkedHashMap<>());
    }

    /** Builds a snapshot from a document that has already been validated. */
    public static LookupConfiguration fromDocument(ConfigurationDocument document) {
        Map<String, DataSource> dataSources = new LinkedHashMap<>();
        for (Map.Entry<String, DataSource> entry : document.getDataSources().entrySet()) {
            dataSources.put(entry.getKey(), entry.getValue().copy());
        }
        Map<String, FieldDefinition> fields = new LinkedHashMap<>();
        for (Map.Entry<String, FieldDefinition> entry : document.getFields().entrySet()) {
            FieldDefinition field = entry.getValue().copy();
            field.setName(entry.getKey());
            fields.put(entry.getKey(), field);
        }
        return new LookupConfiguration(dataSources, document.getSearch().copy(), fields);
    }

    public ConfigurationDocument toDocument() {
        ConfigurationDocument document = new ConfigurationDocument();
        document.setDataSources(getDataSourceMap());
        document.setSearch(getSearch());
        document.setFields(getFieldMap());
        return document;
    }

    /** All fields in definition order, as copies. */
    public List<FieldDefinition> getFields() {
        List<FieldDefinition> list = new ArrayList<>();
        for (FieldDefinition field : fields.values()) {
            list.add(field.copy());
        }
        return list;
    }

    /** All fields by name, in definition order, as copies. */
    public Map<String, FieldDefinition> getFieldMap() {
        Map<String, FieldDefinition> map = new LinkedHashMap<>();
        for (Map.Entry<String, FieldDefinition> entry : fields.entrySet()) {
            map.put(entry.getKey(), entry.getValue().copy());
        }
        return map;
    }

    /** A copy of the field, or null if it is not defined. */
    public FieldDefinition getField(String name) {
        FieldDefinition field = fields.get(name);
        return field == null ? null : field.copy();
    }

    /** The field as stored in this snapshot, without copying. Callers must not change it. */
    FieldDefinition peekField(String name) {
        return fields.get(name);
    }

    public boolean hasField(String name) {
        return fields.containsKey(name);
    }

    public List<String> getFieldNames() {
        return new ArrayList<>(fields.keySet());
    }

    /** All data sources by name, in definition order, as copies. */
    public Map<String, DataSource> getDataSourceMap() {
        Map<String, DataSource> map = new LinkedHashMap<>();
        for (Map.Entry<String, DataSource> entry : dataSources.entrySet()) {
            map.put(entry.getKey(), entry.getValue().copy());
        }
        return map;
    }

    /** A copy of the data source, or null if there is none with this name. */
    public DataSource getDataSource(String name) {
        DataSource source = dataSources.get(name);
        return source == null ? null : source.copy();
    }

    public boolean hasDataSources() {
        return !dataSources.isEmpty();
    }

    /**
     * The name of the data source a query runs against: its {@code source}, or the only data
     * source if it names none. Null if that is not possible.
     */
    public String resolveSource(FieldQuery query) {
        if (query.getSource() != null) {
            return dataSources.containsKey(query.getSource()) ? query.getSource() : null;
        }
        return dataSources.size() == 1 ? dataSources.keySet().iterator().next() : null;
    }

    public SearchSettings getSearch() {
        return search.copy();
    }

    public LookupConfiguration withField(FieldDefinition field) {
        Map<String, FieldDefinition> copy = new LinkedHashMap<>(fields);
        copy.put(field.getName(), field.copy());
        return new LookupConfiguration(new LinkedHashMap<>(dataSources), search, copy);
    }

    public LookupConfiguration withoutField(String name) {
        Map<String, FieldDefinition> copy = new LinkedHashMap<>(fields);
        copy.remove(name);
        return new LookupConfiguration(new LinkedHashMap<>(dataSources), search, copy);
    }

    public LookupConfiguration withDataSource(String name, DataSource dataSource) {
        Map<String, DataSource> copy = new LinkedHashMap<>(dataSources);
        copy.put(name, dataSource.copy());
        return new LookupConfiguration(copy, search, new LinkedHashMap<>(fields));
    }

    public LookupConfiguration withoutDataSource(String name) {
        Map<String, DataSource> copy = new LinkedHashMap<>(dataSources);
        copy.remove(name);
        return new LookupConfiguration(copy, search, new LinkedHashMap<>(fields));
    }

    public LookupConfiguration withSearch(SearchSettings search) {
        return new LookupConfiguration(new LinkedHashMap<>(dataSources), search.copy(), new LinkedHashMap<>(fields));
    }
}
