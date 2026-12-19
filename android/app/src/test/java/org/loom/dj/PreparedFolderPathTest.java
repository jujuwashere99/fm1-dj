/*
 * SPDX-License-Identifier: GPL-3.0-only
 */
package org.loom.dj;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

import java.io.IOException;
import org.junit.Test;

public class PreparedFolderPathTest {
    @Test
    public void acceptsRelativeNestedFolders() throws Exception {
        assertEquals("House/Disco/2026", PreparedBundle.safeFolderPath("House/Disco/2026"));
    }

    @Test
    public void rejectsTraversalAbsoluteAndEmptySegments() {
        for (String value : new String[] {"", "/House", "House/", "House//Disco",
                "../House", "House/../Disco", "House\\Disco", ".hidden"}) {
            try {
                PreparedBundle.safeFolderPath(value);
                fail("Accepted unsafe folder: " + value);
            } catch (IOException expected) { }
        }
    }
}
