package org.dbpedia.lookup.config;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * An immutable snapshot of the whole configuration: fields, data source and search settings.
 * Changes create a new snapshot; readers keep using the one they took.
 */
public final class LookupConfiguration {

    private final Map<String, FieldDefinition> fields;

    private final DataSource dataSource;

    private final SearchSettings search;

    private LookupConfiguration(Map<String, FieldDefinition> fields, DataSource dataSource, SearchSettings search) {
        this.fields = Collections.unmodifiableMap(fields);
        this.dataSource = dataSource;
        this.search = search;
    }

    public static LookupConfiguration empty() {
        return new LookupConfiguration(new TreeMap<>(), null, new SearchSettings());
    }

    /** Builds a snapshot from a document that has already been validated. */
    public static LookupConfiguration fromDocument(ConfigurationDocument document) {
        TreeMap<String, FieldDefinition> fields = new TreeMap<>();
        for (FieldDefinition field : document.getFields()) {
            fields.put(field.getName(), field.copy());
        }
        DataSource dataSource = document.getDataSource() == null ? null : document.getDataSource().copy();
        return new LookupConfiguration(fields, dataSource, document.getSearch().copy());
    }

    public ConfigurationDocument toDocument() {
        ConfigurationDocument document = new ConfigurationDocument();
        document.setDataSource(getDataSource());
        document.setSearch(getSearch());
        document.setFields(getFields());
        return document;
    }

    /** All fields sorted by name, as copies. */
    public List<FieldDefinition> getFields() {
        List<FieldDefinition> list = new ArrayList<>();
        for (FieldDefinition field : fields.values()) {
            list.add(field.copy());
        }
        return list;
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

    /** A copy of the data source, or null if none is configured. */
    public DataSource getDataSource() {
        return dataSource == null ? null : dataSource.copy();
    }

    public SearchSettings getSearch() {
        return search.copy();
    }

    public LookupConfiguration withField(FieldDefinition field) {
        TreeMap<String, FieldDefinition> copy = new TreeMap<>(fields);
        copy.put(field.getName(), field.copy());
        return new LookupConfiguration(copy, dataSource, search);
    }

    public LookupConfiguration withoutField(String name) {
        TreeMap<String, FieldDefinition> copy = new TreeMap<>(fields);
        copy.remove(name);
        return new LookupConfiguration(copy, dataSource, search);
    }

    public LookupConfiguration withDataSource(DataSource dataSource) {
        return new LookupConfiguration(new TreeMap<>(fields), dataSource == null ? null : dataSource.copy(), search);
    }

    public LookupConfiguration withSearch(SearchSettings search) {
        return new LookupConfiguration(new TreeMap<>(fields), dataSource, search.copy());
    }
}
