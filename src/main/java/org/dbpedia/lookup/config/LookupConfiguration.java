package org.dbpedia.lookup.config;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/**
 * The whole configuration: data sources, search settings and fields. It is the content of
 * {@code config.yml} and of {@code GET /api/config}; all keys are optional. Data sources and
 * fields are maps from their names to their definitions, in the order they were defined.
 *
 * <p>
 * Immutable: a change creates a new configuration, and readers keep using the one they took.
 */
@JsonPropertyOrder({ "dataSources", "search", "fields" })
public record LookupConfiguration(Map<String, DataSource> dataSources, SearchSettings search,
        Map<String, FieldDefinition> fields) {

    public LookupConfiguration {
        dataSources = Collections.unmodifiableMap(dataSources == null ? new LinkedHashMap<>() : new LinkedHashMap<>(dataSources));
        search = search == null ? SearchSettings.DEFAULT : search;
        Map<String, FieldDefinition> named = new LinkedHashMap<>();
        if (fields != null) {
            // Each field takes its name from its key; an empty entry is a field with all defaults
            fields.forEach((name, field) -> named.put(name,
                    (field == null ? new FieldDefinition(null, null, null, null) : field).withName(name)));
        }
        fields = Collections.unmodifiableMap(named);
    }

    public static LookupConfiguration empty() {
        return new LookupConfiguration(null, null, null);
    }

    /** All fields in definition order. */
    public List<FieldDefinition> fieldList() {
        return new ArrayList<>(fields.values());
    }

    /** The field, or null if it is not defined. */
    public FieldDefinition field(String name) {
        return fields.get(name);
    }

    public boolean hasField(String name) {
        return fields.containsKey(name);
    }

    public boolean hasDataSources() {
        return !dataSources.isEmpty();
    }

    public List<String> fieldNames() {
        return new ArrayList<>(fields.keySet());
    }

    /** The data source, or null if there is none with this name. */
    public DataSource dataSource(String name) {
        return dataSources.get(name);
    }

    /**
     * The name of the data source a query runs against: its {@code source}, or the only data
     * source if it names none. Null if that is not possible.
     */
    public String resolveSource(FieldQuery query) {
        if (query.source() != null) {
            return dataSources.containsKey(query.source()) ? query.source() : null;
        }
        return dataSources.size() == 1 ? dataSources.keySet().iterator().next() : null;
    }

    public LookupConfiguration withField(FieldDefinition field) {
        Map<String, FieldDefinition> copy = new LinkedHashMap<>(fields);
        copy.put(field.name(), field);
        return new LookupConfiguration(dataSources, search, copy);
    }

    public LookupConfiguration withoutField(String name) {
        Map<String, FieldDefinition> copy = new LinkedHashMap<>(fields);
        copy.remove(name);
        return new LookupConfiguration(dataSources, search, copy);
    }

    public LookupConfiguration withDataSource(String name, DataSource dataSource) {
        Map<String, DataSource> copy = new LinkedHashMap<>(dataSources);
        copy.put(name, dataSource);
        return new LookupConfiguration(copy, search, fields);
    }

    public LookupConfiguration withoutDataSource(String name) {
        Map<String, DataSource> copy = new LinkedHashMap<>(dataSources);
        copy.remove(name);
        return new LookupConfiguration(copy, search, fields);
    }

    public LookupConfiguration withSearch(SearchSettings search) {
        return new LookupConfiguration(dataSources, search, fields);
    }
}
