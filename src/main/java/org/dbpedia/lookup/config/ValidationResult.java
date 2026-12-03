package org.dbpedia.lookup.config;

import java.util.ArrayList;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/**
 * Errors and warnings collected while validating a request. Serialized as the error body of
 * every 4xx response: {@code {"errors": [...], "warnings": [...]}}.
 */
@JsonPropertyOrder({ "errors", "warnings" })
public class ValidationResult {

    private final List<String> errors = new ArrayList<>();

    private final List<String> warnings = new ArrayList<>();

    public static ValidationResult error(String message) {
        ValidationResult result = new ValidationResult();
        result.addError(message);
        return result;
    }

    public void addError(String message) {
        errors.add(message);
    }

    public void addWarning(String message) {
        warnings.add(message);
    }

    public ValidationResult merge(ValidationResult other) {
        errors.addAll(other.errors);
        warnings.addAll(other.warnings);
        return this;
    }

    public List<String> getErrors() {
        return errors;
    }

    public List<String> getWarnings() {
        return warnings;
    }

    @JsonIgnore
    public boolean isValid() {
        return errors.isEmpty();
    }
}
