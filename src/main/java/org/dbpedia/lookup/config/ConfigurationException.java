package org.dbpedia.lookup.config;

/**
 * A rejected request, with the HTTP status to answer with and the errors and warnings to report.
 */
public class ConfigurationException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final int status;

    private final ValidationResult result;

    public ConfigurationException(int status, ValidationResult result) {
        super(String.join("; ", result.getErrors()));
        this.status = status;
        this.result = result;
    }

    public ConfigurationException(int status, String message) {
        this(status, ValidationResult.error(message));
    }

    public int getStatus() {
        return status;
    }

    public ValidationResult getResult() {
        return result;
    }
}
