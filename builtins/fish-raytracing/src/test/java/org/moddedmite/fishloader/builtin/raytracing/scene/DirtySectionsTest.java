package org.moddedmite.fishloader.builtin.raytracing.scene;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DirtySectionsTest {
    @Test void distantPageMakesProgressUnderContinuousEdits() {
        var dirty = new DirtySections();
        var keys = new SectionKey[512];
        keys[0] = new SectionKey(0, 0, 0);
        keys[1] = new SectionKey(-4, -4, -4);
        dirty.mark(1, false);
        for (int i = 0; i < 7; i++) {
            dirty.mark(0, true);
            assertEquals(0, dirty.take(keys, keys[0]));
        }
        dirty.mark(0, true);
        assertEquals(1, dirty.take(keys, keys[0]));
        assertEquals(0, dirty.take(keys, keys[0]));
        assertEquals(-1, dirty.take(keys, keys[0]));
    }
}
