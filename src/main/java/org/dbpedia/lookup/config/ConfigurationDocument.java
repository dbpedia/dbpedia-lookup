package org.dbpedia.lookup.config;

import java.util.LinkedHashMap;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/**
 * The serialized form of a whole configuration: the configuration file ({@code config.yml})
 * and the response of {@code GET /api/config}. All keys are optional. Data sources and fields
 * are maps from their names to their definitions, in the order they were written.
 */
@JsonPropertyOrder({ "dataSources", "search", "fields" })
public class ConfigurationDocument {

    private Map<String, DataSource> dataSources = new LinkedHashMap<>();

    private SearchSettings search = new SearchSettings();

    private Map<String, FieldDefinition> fields = new LinkedHashMap<>();

    public Map<String, DataSource> getDataSources() {
        return dataSources;
    }

    public void setDataSources(Map<String, DataSource> dataSources) {
        this.dataSources = dataSources == null ? new LinkedHashMap<>() : new LinkedHashMap<>(dataSources);
    }

    public SearchSettings getSearch() {
        return search;
    }

    public void setSearch(SearchSettings search) {
        this.search = search == null ? new SearchSettings() : search;
    }

    public Map<String, FieldDefinition> getFields() {
        return fields;
    }

    /** Sets the fields; each takes its name from its key. */
    public void setFields(Map<String, FieldDefinition> fields) {
        this.fields = new LinkedHashMap<>();
        if (fields != null) {
            for (Map.Entry<String, FieldDefinition> entry : fields.entrySet()) {
                FieldDefinition field = entry.getValue() == null ? new FieldDefinition() : entry.getValue();
                field.setName(entry.getKey());
                this.fields.put(entry.getKey(), field);
            }
        }
    }
}
