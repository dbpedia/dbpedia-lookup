package org.dbpedia.lookup.config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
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
        FieldDefinition omitted = Json.readYaml("{}", FieldDefinition.class);
        FieldDefinition explicit = Json.readYaml("""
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
        first.putField("label", field("label", 1));
        first.putField("comment", field("comment", 2));

        ConfigurationStore second = new ConfigurationStore(LookupConfiguration.empty());
        second.putField("comment", field("comment", 2));
        second.putField("label", field("label", 1));

        assertEquals(Json.etag(first.get().getFieldMap()), Json.etag(second.get().getFieldMap()));
    }

    @Test
    public void snapshotStaysUnchangedAfterAnUpdate() {
        ConfigurationStore store = new ConfigurationStore(LookupConfiguration.empty());
        store.putField("label", field("label", 10));

        LookupConfiguration before = store.get();
        String etagBefore = Json.etag(before.getFields());

        store.putField("label", field("label", 2));

        assertEquals(10f, before.getField("label").getSearch().getWeight(), 0f);
        assertEquals(etagBefore, Json.etag(before.getFields()));
        assertEquals(2f, store.get().getField("label").getSearch().getWeight(), 0f);
    }

    @Test
    public void inputObjectsAreCopied() {
        ConfigurationStore store = new ConfigurationStore(LookupConfiguration.empty());
        FieldDefinition input = field("label", 10);
        store.putField("label", input);

        input.getSearch().setWeight(99);

        assertEquals(10f, store.get().getField("label").getSearch().getWeight(), 0f);
    }

    @Test
    public void putCreatesOrReplacesAndDeleteReportsMissingFields() {
        ConfigurationStore store = new ConfigurationStore(LookupConfiguration.empty());

        assertTrue(store.putField("label", field("label", 1)).isCreated());
        assertFalse(store.putField("label", field("label", 2)).isCreated());
        assertStatus(404, () -> store.deleteField("nope"));

        store.deleteField("label");
        assertNull(store.get().getField("label"));
    }

    @Test
    public void queriesMustFindTheirDataSource() {
        ConfigurationStore store = new ConfigurationStore(LookupConfiguration.empty());
        DataSource sparql = new DataSource();
        sparql.setMode(DataSource.MODE_SPARQL);
        sparql.setSparqlEndpoint("http://example.org/sparql");
        store.putDataSource("dbpedia", sparql);

        FieldDefinition unknown = field("label", 1);
        unknown.setQueries(List.of(new FieldQuery("nope", "SELECT ?s ?l WHERE { ?s ?p ?l . #VALUES# }")));
        assertStatus(400, () -> store.putField("label", unknown));

        FieldDefinition plain = field("label", 1);
        plain.setQueries(List.of(FieldQuery.of("SELECT ?s ?l WHERE { ?s ?p ?l . #VALUES# }")));
        store.putField("label", plain);
        assertEquals("dbpedia", store.get().resolveSource(plain.getQueries().get(0)));

        // A second source would make the query without source ambiguous
        assertStatus(409, () -> store.putDataSource("other", sparql));
        // The query runs against dbpedia, so it cannot be removed
        FieldDefinition named = field("label", 1);
        named.setQueries(List.of(new FieldQuery("dbpedia", "SELECT ?s ?l WHERE { ?s ?p ?l . #VALUES# }")));
        store.putField("label", named);
        store.putDataSource("other", sparql);
        assertStatus(409, () -> store.deleteDataSource("dbpedia"));
        store.deleteDataSource("other");
    }

    @Test
    public void invalidUpdateKeepsThePreviousDefinition() {
        ConfigurationStore store = new ConfigurationStore(LookupConfiguration.empty());
        store.putField("label", field("label", 10));

        FieldDefinition invalid = field("label", 2);
        invalid.setQueries(List.of(FieldQuery.of("SELECT ?a ?b ?c WHERE { ?a ?b ?c }")));
        assertStatus(400, () -> store.putField("label", invalid));

        assertEquals(10f, store.get().getField("label").getSearch().getWeight(), 0f);
    }

    @Test
    public void persistenceSeesEveryChange() {
        ConfigurationStore store = new ConfigurationStore(LookupConfiguration.empty());
        String[] last = new String[1];
        store.setPersistence(configuration -> last[0] = Json.etag(configuration.toDocument()));

        store.putField("label", field("label", 1));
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

        assertStatus(500, () -> store.putField("label", field("label", 1)));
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
