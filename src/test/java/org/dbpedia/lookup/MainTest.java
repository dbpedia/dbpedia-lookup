package org.dbpedia.lookup;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.apache.commons.cli.ParseException;
import org.dbpedia.lookup.server.StartupOptions;
import org.junit.Test;

public class MainTest {

    @Test
    public void versionIsDevOutsideTheJar() {
        assertEquals("dev", Main.getVersion());
    }

    @Test
    public void noArgumentsGiveDefaults() throws Exception {
        StartupOptions options = Main.parse(new String[0]);

        assertEquals(8082, options.getPort());
        assertEquals("./data", options.getDataPath());
        assertEquals(java.nio.file.Paths.get("./data", "index").toString(), options.getIndexPath());
        assertEquals(0, options.getMaxBufferedDocs());
        assertEquals(0, options.getLogInterval());
        assertNull(options.getConfigFile());
        assertNull(options.getFormatTemplate());
    }

    @Test
    public void allOptions() throws Exception {
        StartupOptions options = Main.parse(new String[] { "-p", "9000", "--data", "/data", "--max-buffered-docs",
                "100000", "--log-interval", "50", "--format-template", "t.xsl", "-c", "lookup.yml", "-h", "/www" });

        assertEquals(9000, options.getPort());
        assertEquals("/data", options.getDataPath());
        assertEquals(100000, options.getMaxBufferedDocs());
        assertEquals(50, options.getLogInterval());
        assertEquals("t.xsl", options.getFormatTemplate());
        assertEquals("lookup.yml", options.getConfigFile());
        assertEquals("/www", options.getHome());
    }

    @Test(expected = ParseException.class)
    public void invalidNumberIsRejected() throws Exception {
        Main.parse(new String[] { "-p", "eighty" });
    }

    @Test(expected = ParseException.class)
    public void unknownOptionIsRejected() throws Exception {
        Main.parse(new String[] { "--nope" });
    }
}
