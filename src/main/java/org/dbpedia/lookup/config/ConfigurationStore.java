package org.dbpedia.lookup.config;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * Holds the current configuration snapshot. Readers take a snapshot with {@link #get()} and use
 * it for the whole request; writers validate their change, build a new snapshot and swap it in
 * atomically. Every change is passed to the listeners, e.g. to store it with the index.
 */
public class ConfigurationStore {

    private final AtomicReference<LookupConfiguration> current;

    private final List<Consumer<LookupConfiguration>> listeners = new CopyOnWriteArrayList<>();

    public ConfigurationStore(LookupConfiguration initial) {
        this.current = new AtomicReference<>(initial);
    }

    public LookupConfiguration get() {
        return current.get();
    }

    public void addListener(Consumer<LookupConfiguration> listener) {
        listeners.add(listener);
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
        current.set(next);
        for (Consumer<LookupConfiguration> listener : listeners) {
            listener.accept(next);
        }
    }
}
