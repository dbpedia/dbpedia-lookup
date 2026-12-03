package org.dbpedia.lookup.searcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import java.io.File;
import java.nio.file.Files;
import java.util.HashMap;

import org.dbpedia.lookup.config.LookupConfiguration;
import org.dbpedia.lookup.config.LookupField;
import org.dbpedia.lookup.config.QuerySettings;
import org.dbpedia.lookup.config.SearchSettings;
import org.dbpedia.lookup.indexer.LookupIndex;
import org.json.JSONObject;
import org.junit.Test;

public class LookupSearcherTest {

    private static JSONObject searchWithIndexAt(File indexPath) throws Exception {
        try (LookupIndex index = new LookupIndex(indexPath.toPath(), 0, LookupConfiguration::empty)) {
            SearchSettings settings = new SearchSettings();
            settings.setFormat("JSON");
            LookupSearcher searcher = new LookupSearcher(index);
            return searcher.search(new QuerySettings(settings), new HashMap<LookupField, String>(), null);
        }
    }

    @Test
    public void missingIndexReturnsNoDocuments() throws Exception {
        File root = Files.createTempDirectory("lookup-test").toFile();

        JSONObject result = searchWithIndexAt(new File(root, "does-not-exist"));

        assertNotNull("a search without an index must return a result, not null", result);
        assertEquals(0, result.getJSONArray("docs").length());
    }

    @Test
    public void emptyIndexDirectoryReturnsNoDocuments() throws Exception {
        File emptyDirectory = Files.createTempDirectory("lookup-test").toFile();

        JSONObject result = searchWithIndexAt(emptyDirectory);

        assertNotNull("a search on an empty index directory must return a result, not null", result);
        assertEquals(0, result.getJSONArray("docs").length());
    }
}
