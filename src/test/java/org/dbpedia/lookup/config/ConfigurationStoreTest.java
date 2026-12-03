package org.dbpedia.lookup.config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.fail;

import java.util.List;

import org.junit.Test;

/** Tasks 1.5 and 1.6: canonical ETags and the configuration store. */
public class ConfigurationStoreTest {

    private static FieldDefinition field(String name, float weight) {
        FieldDefinition field = new FieldDefinition();
        field.setName(name);
        field.getSearch().setWeight(weight);
        return field;
    }

    @Test
    public void omittedAndExplicitDefaultsGiveTheSameETag() throws Exception {
        FieldDefinition omitted = Json.readYaml("name: label\n", FieldDefinition.class);
        FieldDefinition explicit = Json.readYaml("""
                name: label
                type: text
                search:
                  weight: 1.0
                  tokenize: true
                  highlight: false
                  aliases: []
                queries: []
                """, FieldDefinition.class);

        assertEquals(Json.etag(omitted), Json.etag(explicit));
    }

    @Test
    public void fieldSetETagDoesNotDependOnCreationOrder() {
        ConfigurationStore first = new ConfigurationStore(LookupConfiguration.empty());
        first.createField(field("label", 1));
        first.createField(field("comment", 2));

        ConfigurationStore second = new ConfigurationStore(LookupConfiguration.empty());
        second.createField(field("comment", 2));
        second.createField(field("label", 1));

        assertEquals(Json.etag(first.get().getFields()), Json.etag(second.get().getFields()));
    }

    @Test
    public void snapshotStaysUnchangedAfterAnUpdate() {
        ConfigurationStore store = new ConfigurationStore(LookupConfiguration.empty());
        store.createField(field("label", 10));

        LookupConfiguration before = store.get();
        String etagBefore = Json.etag(before.getFields());

        store.updateField("label", field("label", 2));

        assertEquals(10f, before.getField("label").getSearch().getWeight(), 0f);
        assertEquals(etagBefore, Json.etag(before.getFields()));
        assertEquals(2f, store.get().getField("label").getSearch().getWeight(), 0f);
    }

    @Test
    public void inputObjectsAreCopied() {
        ConfigurationStore store = new ConfigurationStore(LookupConfiguration.empty());
        FieldDefinition input = field("label", 10);
        store.createField(input);

        input.getSearch().setWeight(99);

        assertEquals(10f, store.get().getField("label").getSearch().getWeight(), 0f);
    }

    @Test
    public void createUpdateDeleteReportConflictsAndMissingFields() {
        ConfigurationStore store = new ConfigurationStore(LookupConfiguration.empty());
        store.createField(field("label", 1));

        assertStatus(409, () -> store.createField(field("label", 1)));
        assertStatus(404, () -> store.updateField("nope", field("nope", 1)));
        assertStatus(400, () -> store.updateField("label", field("title", 1)));
        assertStatus(404, () -> store.deleteField("nope"));

        store.deleteField("label");
        assertNull(store.get().getField("label"));
    }

    @Test
    public void invalidUpdateKeepsThePreviousDefinition() {
        ConfigurationStore store = new ConfigurationStore(LookupConfiguration.empty());
        store.createField(field("label", 10));

        FieldDefinition invalid = field("label", 2);
        invalid.setQueries(List.of("SELECT ?a ?b ?c WHERE { ?a ?b ?c }"));
        assertStatus(400, () -> store.updateField("label", invalid));

        assertEquals(10f, store.get().getField("label").getSearch().getWeight(), 0f);
    }

    @Test
    public void persistenceSeesEveryChange() {
        ConfigurationStore store = new ConfigurationStore(LookupConfiguration.empty());
        String[] last = new String[1];
        store.setPersistence(configuration -> last[0] = Json.etag(configuration.toDocument()));

        store.createField(field("label", 1));
        String afterCreate = last[0];
        store.setSearch(new SearchSettings());
        assertNotEquals(null, afterCreate);
        assertEquals(Json.etag(store.get().toDocument()), last[0]);
    }

    @Test
    public void failedPersistenceKeepsThePreviousConfiguration() {
        ConfigurationStore store = new ConfigurationStore(LookupConfiguration.empty());
        store.setPersistence(configuration -> {
            throw new java.io.IOException("disk full");
        });

        assertStatus(500, () -> store.createField(field("label", 1)));
        assertEquals(0, store.get().getFields().size());
    }

    private static void assertStatus(int status, Runnable action) {
        try {
            action.run();
            fail("expected status " + status);
        } catch (ConfigurationException e) {
            assertEquals(status, e.getStatus());
        }
    }
}
