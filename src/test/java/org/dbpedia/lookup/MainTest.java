package org.dbpedia.lookup;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class MainTest {

    @Test
    public void versionIsDevOutsideTheJar() {
        // Tests run from target/classes, which has no jar manifest
        assertEquals("dev", Main.getVersion());
    }
}
