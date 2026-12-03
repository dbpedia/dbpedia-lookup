package org.dbpedia.lookup.server;

import java.util.Map;

import org.dbpedia.lookup.config.ConfigurationStore;
import org.dbpedia.lookup.config.FieldDefinition;
import org.dbpedia.lookup.config.LookupConfiguration;

/**
 * {@code /api/config/fields}: the field definitions, by name. A change only changes the
 * configuration; it never indexes or removes anything.
 */
public class FieldsServlet extends NamedEntriesServlet<FieldDefinition> {

    private static final long serialVersionUID = 1L;

    @Override
    protected String kind() {
        return "field";
    }

    @Override
    protected String path() {
        return "/api/config/fields";
    }

    @Override
    protected String responseKey() {
        return "field";
    }

    @Override
    protected Class<FieldDefinition> type() {
        return FieldDefinition.class;
    }

    @Override
    protected Map<String, FieldDefinition> all(LookupConfiguration snapshot) {
        return snapshot.getFieldMap();
    }

    @Override
    protected FieldDefinition one(LookupConfiguration snapshot, String name) {
        return snapshot.getField(name);
    }

    @Override
    protected ConfigurationStore.Change put(String name, FieldDefinition value) {
        return store.putField(name, value);
    }

    @Override
    protected void delete(String name) {
        store.deleteField(name);
    }
}
