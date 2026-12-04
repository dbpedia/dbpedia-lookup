package org.dbpedia.lookup.config;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/**
 * Holds the current configuration snapshot. Readers take a snapshot with {@link #get()} and use
 * it for the whole request; writers validate their change, build a new snapshot and swap it in
 * atomically. Writes run one at a time. Each new snapshot is persisted (written to the
 * configuration file) before it becomes current: if persisting fails, the change fails with 500
 * and the previous configuration stays active.
 */
public class ConfigurationStore {

    /** Stores a new configuration, e.g. in the configuration file. */
    public interface Persistence {
        void save(LookupConfiguration configuration) throws IOException;
    }

    private final AtomicReference<LookupConfiguration> current;

    private volatile Persistence persistence;

    /** The outcome of a create-or-replace: whether the entry was created, and the warnings. */
    public static final class Change {
        private final boolean created;

        private final ValidationResult result;

        Change(boolean created, ValidationResult result) {
            this.created = created;
            this.result = result;
        }

        public boolean isCreated() {
            return created;
        }

        public ValidationResult getResult() {
            return result;
        }
    }

    public ConfigurationStore(LookupConfiguration initial) {
        this.current = new AtomicReference<>(initial);
    }

    public LookupConfiguration get() {
        return current.get();
    }

    public void setPersistence(Persistence persistence) {
        this.persistence = persistence;
    }

    /**
     * Runs {@code change} with all writes held off, so that a precondition it checks first
     * (e.g. {@code If-Match}) still holds when it changes the configuration.
     */
    public synchronized <T> T atomically(Supplier<T> change) {
        return change.get();
    }

    /**
     * Creates or replaces the field {@code name}. 400 if it is invalid or a query names a data
     * source that does not exist. The result says whether the field was created.
     */
    public synchronized Change putField(String name, FieldDefinition field) {
        FieldDefinition named = field.withName(name);
        ValidationResult result = Validation.validateField(named);
        if (!result.isValid()) {
            throw new ConfigurationException(400, result);
        }
        boolean created = get().field(name) == null;
        apply(get().withField(named), 400);
        return new Change(created, result);
    }

    /** Deletes a field. 404 if it does not exist. */
    public synchronized void deleteField(String name) {
        if (get().field(name) == null) {
            throw new ConfigurationException(404, "field '" + name + "' does not exist");
        }
        apply(get().withoutField(name), 400);
    }

    /**
     * Creates or replaces the data source {@code name}. 400 if it is invalid; 409 if adding it
     * would leave queries without {@code source} with more than one data source to choose from.
     */
    public synchronized Change putDataSource(String name, DataSource dataSource) {
        ValidationResult result = Validation.validateDataSource(name, dataSource);
        if (!result.isValid()) {
            throw new ConfigurationException(400, result);
        }
        boolean created = get().dataSource(name) == null;
        apply(get().withDataSource(name, dataSource), 409);
        return new Change(created, result);
    }

    /** Deletes a data source. 404 if it does not exist, 409 if queries still run against it. */
    public synchronized void deleteDataSource(String name) {
        if (get().dataSource(name) == null) {
            throw new ConfigurationException(404, "data source '" + name + "' does not exist");
        }
        List<String> users = new ArrayList<>();
        for (FieldDefinition field : get().fieldList()) {
            List<FieldQuery> queries = field.queries();
            for (int i = 0; i < queries.size(); i++) {
                if (name.equals(get().resolveSource(queries.get(i)))) {
                    users.add(field.name() + "[" + i + "]");
                }
            }
        }
        if (!users.isEmpty()) {
            throw new ConfigurationException(409, "data source '" + name + "' is used by " + String.join(", ", users)
                    + "; change or delete those queries first (PUT or DELETE /api/config/fields/{name})");
        }
        apply(get().withoutDataSource(name), 409);
    }

    public synchronized ValidationResult setSearch(SearchSettings search) {
        ValidationResult result = Validation.validateSearch(search);
        if (!result.isValid()) {
            throw new ConfigurationException(400, result);
        }
        apply(get().withSearch(search), 400);
        return result;
    }

    /** Replaces the whole configuration, e.g. from a startup file. 400 if it is invalid. */
    public synchronized ValidationResult replace(LookupConfiguration configuration) {
        ValidationResult result = Validation.validateConfiguration(configuration);
        if (!result.isValid()) {
            throw new ConfigurationException(400, result);
        }
        apply(configuration, 400);
        return result;
    }

    /**
     * Makes {@code next} current: checks that every query finds its data source (else
     * {@code status}), persists it, then swaps it in.
     */
    private void apply(LookupConfiguration next, int status) {
        ValidationResult references = Validation.validateReferences(next);
        if (!references.isValid()) {
            throw new ConfigurationException(status, references);
        }
        Persistence target = persistence;
        if (target != null) {
            try {
                target.save(next);
            } catch (IOException e) {
                throw new ConfigurationException(500, "the configuration could not be stored, nothing was changed: " + e);
            }
        }
        current.set(next);
    }
}
