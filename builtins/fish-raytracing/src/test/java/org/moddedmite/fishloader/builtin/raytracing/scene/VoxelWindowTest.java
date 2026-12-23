package org.moddedmite.fishloader.builtin.raytracing.scene;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

class VoxelWindowTest {
    private static final SectionKey CENTER = new SectionKey(0, 4, 0);
    private final VoxelWindow window = new VoxelWindow();
    private final Map<SectionKey, int[]> pages = new HashMap<>();
    private final VoxelWindow.Sink sink = (x, y, z, words) ->
            pages.put(new SectionKey(x, y, z), words == null ? null : words.clone());
    private final VoxelWindow.Reader solid = (key, page) -> {
        page.occupy(0, 0, 0);
        page.occupy(15, 15, 15);
        return true;
    };

    @Test void negativeCoordinatesAndBitOrder() {
        assertEquals(new SectionKey(-1, 0, 1), SectionKey.at(-0.01, 15.99, 16));
        assertEquals(new SectionKey(-2, -1, 0), SectionKey.at(-16.01, -16, 0));
        assertEquals(511, new SectionKey(-1, -1, -1).slot());
        var page = new VoxelPage();
        page.occupy(15, 0, 1);
        page.occupy(0, 0, 2);
        page.occupy(3, 2, 5);
        assertEquals(Integer.MIN_VALUE, page.words[0]);
        assertEquals(1, page.words[1]);
        assertEquals(1 << 19, page.words[18]);
    }

    @Test void slideAndTeleportInvalidateBeforeBudgetedReads() {
        assertEquals(512, window.update(CENTER, solid, sink, 512, Long.MAX_VALUE));
        assertEquals(512, pages.size());
        assertEquals(Integer.MIN_VALUE, pages.get(CENTER)[127]);
        pages.clear();
        var east = new SectionKey(1, 4, 0);
        assertEquals(0, window.update(east, solid, sink, 0, 0));
        assertEquals(64, pages.size());
        assertTrue(pages.entrySet().stream().allMatch(e -> e.getKey().x() == 4 && e.getValue() == null));
        assertEquals(64, window.update(east, solid, sink, 512, Long.MAX_VALUE));
        assertEquals(120, window.update(new SectionKey(2, 4, -1), solid, sink, 512, Long.MAX_VALUE));
        for (int offset : new int[]{10, 18, 2}) {
            pages.clear();
            window.update(new SectionKey(offset, 4, -1), solid, sink, 0, 0);
            assertEquals(512, window.pending());
            assertEquals(512, pages.size());
            assertTrue(pages.values().stream().allMatch(java.util.Objects::isNull));
        }
    }

    @Test void repeatedEditWinsOverColdFillAndNeverLeaksScratchBits() {
        assertEquals(1, window.update(CENTER, solid, sink, 8, 0));
        assertEquals(511, window.pending());
        for (int i = 0; i < 10000; i++) window.changed(0, 0, 1 << 4, true);
        assertEquals(512, window.pending());
        window.update(CENTER, (key, page) -> true, sink, 1, Long.MAX_VALUE);
        assertArrayEquals(new int[128], pages.get(CENTER));
        window.changed(0, 0, 1 << 4, true);
        window.update(CENTER, solid, sink, 1, Long.MAX_VALUE);
        assertEquals(1, pages.get(CENTER)[0]);
        window.changed(0, 0, 0xffff, false);
        window.update(CENTER, (key, page) -> false, sink, 8, Long.MAX_VALUE);
        assertNull(pages.get(CENTER));
    }

    @Test void notificationDuringReadRejectsStaleSnapshot() {
        var first = new AtomicBoolean(true);
        window.update(CENTER, (key, page) -> {
            assertEquals(CENTER, key);
            if (first.getAndSet(false)) window.changed(0, 0, 1 << 4, true);
            return solid.read(key, page);
        }, sink, 1, Long.MAX_VALUE);
        assertNull(pages.get(CENTER));
        window.update(CENTER, (key, page) -> true, sink, 1, Long.MAX_VALUE);
        assertArrayEquals(new int[128], pages.get(CENTER));
    }

    @Test void masksAndAuditsRecoverSilentChanges() {
        window.update(CENTER, solid, sink, 512, Long.MAX_VALUE);
        window.changed(8, 0, 0xffff, false);
        window.changed(0, 0, (1 << 2) | (1 << 4) | (1 << 12), false);
        assertEquals(2, window.pending());
        window.update(CENTER, (key, page) -> false, sink, 8, Long.MAX_VALUE);
        assertNull(pages.get(CENTER));
        assertNotNull(pages.get(new SectionKey(0, 3, 0)));
        for (int i = 0; i < 512; i++) window.update(CENTER, solid, sink, 8, Long.MAX_VALUE);
        assertEquals(1, pages.get(CENTER)[0]);
    }
}
