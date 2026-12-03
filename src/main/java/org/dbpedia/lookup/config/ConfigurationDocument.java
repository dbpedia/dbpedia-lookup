package org.dbpedia.lookup.config;

import java.util.ArrayList;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/**
 * The serialized form of a whole configuration: the configuration file ({@code config.yml})
 * and the response of {@code GET /api/config}. All keys are optional.
 */
@JsonPropertyOrder({ "dataSource", "search", "fields" })
public class ConfigurationDocument {

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private DataSource dataSource;

    private SearchSettings search = new SearchSettings();

    private List<FieldDefinition> fields = new ArrayList<>();

    public DataSource getDataSource() {
        return dataSource;
    }

    public void setDataSource(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    public SearchSettings getSearch() {
        return search;
    }

    public void setSearch(SearchSettings search) {
        this.search = search == null ? new SearchSettings() : search;
    }

    public List<FieldDefinition> getFields() {
        return fields;
    }

    public void setFields(List<FieldDefinition> fields) {
        this.fields = fields == null ? new ArrayList<>() : new ArrayList<>(fields);
    }
}
