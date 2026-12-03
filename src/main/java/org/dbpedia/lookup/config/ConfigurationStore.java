package org.dbpedia.lookup.config;

import java.io.IOException;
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

    /** Creates a field. 409 if it exists, 400 if it is invalid. Returns the warnings. */
    public synchronized ValidationResult createField(FieldDefinition field) {
        FieldDefinition copy = field.copy();
        ValidationResult result = Validation.validateField(copy);
        if (!result.isValid()) {
            throw new ConfigurationException(400, result);
        }
        if (get().hasField(copy.getName())) {
            throw new ConfigurationException(409, "field '" + copy.getName() + "' exists, use PUT /api/config/fields/"
                    + copy.getName() + " to change it");
        }
        apply(get().withField(copy));
        return result;
    }

    /** Replaces an existing field. 404 if it does not exist, 400 on a rename or if it is invalid. */
    public synchronized ValidationResult updateField(String name, FieldDefinition field) {
        if (!get().hasField(name)) {
            throw new ConfigurationException(404, "field '" + name + "' does not exist, use POST /api/config/fields to create it");
        }
        FieldDefinition copy = field.copy();
        if (copy.getName() == null) {
            copy.setName(name);
        } else if (!copy.getName().equals(name)) {
            throw new ConfigurationException(400, name + ": the body names the field '" + copy.getName()
                    + "', renaming is not supported (create the new field and delete the old one)");
        }
        ValidationResult result = Validation.validateField(copy);
        if (!result.isValid()) {
            throw new ConfigurationException(400, result);
        }
        apply(get().withField(copy));
        return result;
    }

    /** Deletes a field. 404 if it does not exist. */
    public synchronized void deleteField(String name) {
        if (!get().hasField(name)) {
            throw new ConfigurationException(404, "field '" + name + "' does not exist");
        }
        apply(get().withoutField(name));
    }

    public synchronized ValidationResult setDataSource(DataSource dataSource) {
        DataSource copy = dataSource.copy();
        ValidationResult result = Validation.validateDataSource(copy);
        if (!result.isValid()) {
            throw new ConfigurationException(400, result);
        }
        apply(get().withDataSource(copy));
        return result;
    }

    public synchronized ValidationResult setSearch(SearchSettings search) {
        SearchSettings copy = search.copy();
        ValidationResult result = Validation.validateSearch(copy);
        if (!result.isValid()) {
            throw new ConfigurationException(400, result);
        }
        apply(get().withSearch(copy));
        return result;
    }

    /** Replaces the whole configuration, e.g. from a startup file. 400 if it is invalid. */
    public synchronized ValidationResult replace(ConfigurationDocument document) {
        ValidationResult result = Validation.validateDocument(document);
        if (!result.isValid()) {
            throw new ConfigurationException(400, result);
        }
        apply(LookupConfiguration.fromDocument(document));
        return result;
    }

    private void apply(LookupConfiguration next) {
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
