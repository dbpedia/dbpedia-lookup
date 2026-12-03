package org.dbpedia.lookup.indexer;

import java.util.ArrayList;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/**
 * What an index run did, per field and per query: returned as the JSON response of
 * {@code POST /api/index/run} and {@code POST /api/index/rebuild} and written to the log.
 */
@JsonPropertyOrder({ "status", "documents", "fields", "warnings", "durationMs" })
public class RunReport {

    public static final String SUCCESS = "success";

    public static final String PARTIAL = "partial";

    private final Documents documents = new Documents();

    private final List<FieldReport> fields = new ArrayList<>();

    private final List<String> warnings = new ArrayList<>();

    private long durationMs;

    public String getStatus() {
        for (FieldReport field : fields) {
            for (QueryReport query : field.queries) {
                if (query.error != null) {
                    return PARTIAL;
                }
            }
        }
        return SUCCESS;
    }

    public Documents getDocuments() {
        return documents;
    }

    public List<FieldReport> getFields() {
        return fields;
    }

    public List<String> getWarnings() {
        return warnings;
    }

    public long getDurationMs() {
        return durationMs;
    }

    void setDurationMs(long durationMs) {
        this.durationMs = durationMs;
    }

    FieldReport addField(String name) {
        FieldReport field = new FieldReport(name);
        fields.add(field);
        return field;
    }

    void addWarning(String warning) {
        warnings.add(warning);
    }

    @JsonPropertyOrder({ "written", "deleted" })
    public static class Documents {
        private int written;

        private int deleted;

        public int getWritten() {
            return written;
        }

        public int getDeleted() {
            return deleted;
        }

        void set(int written, int deleted) {
            this.written = written;
            this.deleted = deleted;
        }
    }

    @JsonPropertyOrder({ "name", "queries" })
    public static class FieldReport {
        private final String name;

        private final List<QueryReport> queries = new ArrayList<>();

        FieldReport(String name) {
            this.name = name;
        }

        public String getName() {
            return name;
        }

        public List<QueryReport> getQueries() {
            return queries;
        }

        QueryReport addQuery(int position, String source) {
            QueryReport query = new QueryReport(position, source);
            queries.add(query);
            return query;
        }
    }

    @JsonPropertyOrder({ "query", "source", "skipped", "bindings", "durationMs", "error" })
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class QueryReport {
        private final int query;

        private final String source;

        private Boolean skipped;

        private long bindings;

        private long durationMs;

        private String error;

        QueryReport(int query, String source) {
            this.query = query;
            this.source = source;
        }

        /** Position of the query in the field's {@code queries} list, from 0. */
        public int getQuery() {
            return query;
        }

        /** The data source the query ran against. */
        public String getSource() {
            return source;
        }

        /** True if the query did not run (it cannot be restricted to the run's documents). */
        public Boolean getSkipped() {
            return skipped;
        }

        public long getBindings() {
            return bindings;
        }

        public long getDurationMs() {
            return durationMs;
        }

        public String getError() {
            return error;
        }

        void skip() {
            this.skipped = true;
        }

        void finish(long bindings, long durationMs, String error) {
            this.bindings = bindings;
            this.durationMs = durationMs;
            this.error = error;
        }
    }
}
