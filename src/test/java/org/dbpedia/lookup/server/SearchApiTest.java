package org.dbpedia.lookup.server;

import static org.dbpedia.lookup.server.TestLookup.first;
import static org.dbpedia.lookup.server.TestLookup.ids;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import com.fasterxml.jackson.databind.JsonNode;

/** Search on the field definitions: overrides, settings, undefined fields, concurrency, XML. */
public class SearchApiTest {

    static final String LABEL = "{\"name\":\"label\",\"type\":\"text\",\"search\":{\"weight\":10,\"queryByDefault\":true},"
            + "\"queries\":[\"SELECT ?s ?l WHERE { ?s <http://www.w3.org/2000/01/rdf-schema#label> ?l . #VALUES# }\"]}";

    static final String LEGACY = "{\"name\":\"legacy\",\"type\":\"text\","
            + "\"queries\":[\"SELECT ?s ?l WHERE { ?s <http://example.org/legacy> ?l . #VALUES# }\"]}";

    private TestLookup lookup;

    @Before
    public void setUp() throws Exception {
        lookup = start(new StartupOptions());
    }

    private static TestLookup start(StartupOptions options) throws Exception {
        TestLookup lookup = TestLookup.start(options);
        StringBuilder data = new StringBuilder("@prefix ex: <http://example.org/> .\n"
                + "@prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .\n");
        for (int i = 0; i < 60; i++) {
            data.append("ex:berlin").append(i).append(" rdfs:label \"Berlin ").append(i).append("\" ; ex:legacy \"foo\" .\n");
        }
        lookup.memoryDataSource(TestLookup.turtle(data.toString()));
        lookup.createField(IndexingTest.ID_FIELD);
        lookup.createField(LABEL);
        lookup.createField(LEGACY);
        assertEquals(200, lookup.form("/api/index/rebuild").statusCode());
        return lookup;
    }

    @After
    public void tearDown() throws Exception {
        lookup.close();
    }

    private static double score(JsonNode result) {
        return Double.parseDouble(first(result.get("docs").get(0), "score"));
    }

    @Test
    public void freshSettingsFindDocuments() throws Exception {
        JsonNode result = lookup.search("query", "berlin");

        assertEquals(60, result.get("docs").size());
    }

    @Test
    public void emptyIndexReturnsNoDocs() throws Exception {
        try (TestLookup empty = TestLookup.start()) {
            HttpResponse<String> response = empty.get("/api/search?query=x");
            assertEquals(200, response.statusCode());
            assertEquals("{\"docs\":[]}", response.body().trim());
        }
    }

    @Test
    public void overridePerRequest() throws Exception {
        double weight10 = score(lookup.search("query", "Berlin 7"));
        double weight2 = score(lookup.search("query", "Berlin 7", "labelWeight", "2"));
        double again = score(lookup.search("query", "Berlin 7"));

        assertTrue(weight2 < weight10);
        assertEquals(weight10, again, 1e-6);
    }

    @Test
    public void changedWeightAppliesImmediately() throws Exception {
        double before = score(lookup.search("query", "Berlin 7"));

        lookup.putField(LABEL.replace("\"weight\":10", "\"weight\":1"));

        assertTrue(score(lookup.search("query", "Berlin 7")) < before);
    }

    @Test
    public void changedQueriesLeaveTheIndexAsItIs() throws Exception {
        lookup.putField(LABEL.replace("rdf-schema#label", "rdf-schema#comment"));

        assertEquals(60, lookup.search("query", "berlin").get("docs").size());
    }

    @Test
    public void undefinedFieldInTheIndexIsNotSearched() throws Exception {
        assertEquals(60, lookup.search("legacy", "foo").get("docs").size());

        assertEquals(204, lookup.delete("/api/config/fields/legacy").statusCode());

        assertTrue(ids(lookup.search("legacy", "foo")).isEmpty());
        // Its stored values stay in the documents
        JsonNode doc = lookup.document("http://example.org/berlin1");
        assertEquals("foo", first(doc, "legacy"));
    }

    @Test
    public void newDefaultResultCount() throws Exception {
        lookup.put("/api/config/search", "{\"maxResults\":20}");

        assertEquals(20, lookup.search("query", "berlin").get("docs").size());
    }

    @Test
    public void capStillAppliesToOverrides() throws Exception {
        lookup.put("/api/config/search", "{\"maxResultsCap\":50}");

        assertEquals(50, lookup.search("query", "berlin", "maxResults", "500").get("docs").size());
    }

    @Test
    public void aliasesWork() throws Exception {
        lookup.putField(LABEL.replace("\"weight\":10", "\"weight\":10,\"aliases\":[\"name\"]"));

        assertEquals(List.of("http://example.org/berlin7"),
                ids(lookup.search("name", "Berlin 7", "nameRequired", "true", "labelRequired", "true", "maxResults", "1")));
    }

    @Test
    public void refreshIs204() throws Exception {
        assertEquals(204, lookup.post("/api/search/refresh", "").statusCode());
    }

    @Test
    public void searchesDuringFieldUpdatesAllSucceed() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(4);
        AtomicBoolean done = new AtomicBoolean(false);
        try {
            List<Future<Integer>> searches = new ArrayList<>();
            for (int t = 0; t < 3; t++) {
                searches.add(pool.submit(() -> {
                    int count = 0;
                    while (!done.get()) {
                        HttpResponse<String> response = lookup.get("/api/search?query=berlin");
                        if (response.statusCode() != 200) {
                            throw new AssertionError(response.body());
                        }
                        count++;
                    }
                    return count;
                }));
            }
            for (int i = 0; i < 40; i++) {
                String weight = "\"weight\":" + (i % 2 == 0 ? 3 : 10);
                assertEquals(200, lookup.putField(LABEL.replace("\"weight\":10", weight)).statusCode());
            }
            done.set(true);
            for (Future<Integer> search : searches) {
                assertTrue(search.get() > 0);
            }
        } finally {
            done.set(true);
            pool.shutdown();
        }
    }

    @Test
    public void highlightKeepsTheWholeValue() throws Exception {
        String sentence = "A long label with many words before the match, long enough to be more than one "
                + "highlighter fragment, and the word near its end is Potsdam, followed by a few more words.";
        String huge = "word ".repeat(12000) + "Potsdam at the very end";
        try (TestLookup highlighting = TestLookup.start()) {
            highlighting.memoryDataSource(TestLookup.turtle("@prefix ex: <http://example.org/> .\n"
                    + "@prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .\n"
                    + "ex:sentence rdfs:label \"" + sentence + "\" .\n"
                    + "ex:huge rdfs:label \"" + huge + "\" .\n"));
            highlighting.createField(IndexingTest.ID_FIELD);
            highlighting.createField(LABEL.replace("\"queryByDefault\":true", "\"queryByDefault\":true,\"highlight\":true"));
            assertEquals(200, highlighting.form("/api/index/rebuild").statusCode());

            JsonNode json = highlighting.search("query", "potsdam");
            JsonNode full = highlighting.search("query", "potsdam", "format", "JSON_FULL");

            assertEquals(2, json.get("docs").size());
            for (JsonNode doc : json.get("docs")) {
                String expected = first(doc, "id").endsWith("sentence") ? sentence : huge;
                String highlighted = first(doc, "label");
                assertTrue(highlighted, highlighted.contains("<B>Potsdam</B>"));
                assertEquals(expected, highlighted.replace("<B>", "").replace("</B>", ""));
            }
            for (JsonNode doc : full.get("docs")) {
                JsonNode label = doc.get("label").get(0);
                String highlighted = label.get("highlight").asText();
                assertTrue(highlighted, highlighted.contains("<B>Potsdam</B>"));
                assertEquals(label.get("value").asText(), highlighted.replace("<B>", "").replace("</B>", ""));
            }
        }
    }

    @Test
    public void xmlResultUsesTheFormatTemplate() throws Exception {
        Path template = Files.createTempFile("lookup", ".xsl");
        Files.writeString(template, "<xsl:stylesheet version=\"1.0\" xmlns:xsl=\"http://www.w3.org/1999/XSL/Transform\">"
                + "<xsl:template match=\"/\"><found><xsl:value-of select=\"count(//result)\"/></found></xsl:template>"
                + "</xsl:stylesheet>");
        try (TestLookup withTemplate = start(new StartupOptions().setFormatTemplate(template.toString()))) {
            HttpResponse<String> response = withTemplate.get("/api/search?query=berlin&format=XML&maxResults=3");

            assertEquals(200, response.statusCode());
            assertTrue(response.body(), response.body().contains("<found>"));
        }
    }
}
