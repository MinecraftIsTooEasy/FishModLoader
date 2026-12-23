package org.moddedmite.fishloader.builtin.raytracing.scene;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.moddedmite.fishloader.builtin.raytracing.scene.VoxelShape.*;

class VoxelShapeTest {
    @Test void stairTurnsRespectHalfAndSideContinuation() {
        int[] straight = {10, 5, 12, 3};
        for (int i = 0; i < 8; i++)
            assertEquals((i < 4 ? LOWER : UPPER) | straight[i & 3], stairs(i, -1, -1, -1, -1));
        assertEquals(LOWER | 8, stairs(0, 2, -1, -1, -1));
        assertEquals(LOWER | 14, stairs(0, -1, 2, -1, -1));
        assertEquals(LOWER | 10, stairs(0, 2, -1, -1, 0));
        assertEquals(LOWER | 10, stairs(0, -1, 2, 0, -1));
        assertEquals(LOWER | 10, stairs(0, 6, -1, -1, -1));
        assertEquals(UPPER | 8, stairs(4, 6, -1, -1, -1));
    }

    @Test void shapeBytesAndOccupancyAreIndependent() {
        var page = new VoxelPage(true);
        page.occupy(12, 15, 15);
        page.shape(13, 15, 15, LEAVES + 2);
        page.shape(14, 15, 15, FENCE | 9);
        page.shape(15, 15, 15, UPPER | 14);
        page.torch(0, 0, 0, 5, 14);
        assertEquals(0xf0000000, page.words[127]);
        assertEquals(0x3e190300, page.words[1151]);
        page.clear();
        assertArrayEquals(new int[1152], page.words);
        assertEquals(0, page.count);
        assertEquals(128, new VoxelPage().words.length);
    }

    @Test void waterReceivesReflectionsWithoutOccludingLight() {
        var page = new VoxelPage(true);
        page.water(0, 0, 0);
        page.shape(1, 0, 0, CUBE + 3);
        assertEquals(2, page.words[0]);
        assertEquals(WATER | ((CUBE + 3) << 8), page.words[128]);
        page.clear();
        assertEquals(0, page.words[128]);
    }

    @Test void selectNearestFlamesInLocalSpaceAndRetireBeforeReread() {
        var window = new VoxelWindow(true);
        var center = new SectionKey(-1_000_000, 4, 0);
        VoxelWindow.Sink sink = (x, y, z, words) -> {};
        VoxelWindow.Reader reader = (key, page) -> {
            if (!key.equals(center)) return false;
            for (int i = 10; i > 0; i--) page.torch(i, 0, 0, 5, 14);
            page.torch(0, 0, 0, 1, 13);
            page.torch(0, 0, 1, 2, 0);
            return true;
        };
        window.update(center, reader, sink, 1, Long.MAX_VALUE);
        assertArrayEquals(new float[]{.25f, .825f, .5f, 13, 1.5f, .625f, .5f, 14,
                        2.5f, .625f, .5f, 14, 3.5f, .625f, .5f, 14},
                window.lights(-16_000_000, 64, 0), .00001f);
        window.changed(center.x(), 0, 1 << 4, true);
        window.update(center, reader, sink, 0, 0);
        assertArrayEquals(new float[16], window.lights(-16_000_000, 64, 0));
        window.update(center, reader, sink, 1, Long.MAX_VALUE);
        var other = new SectionKey(center.x() + 8, 4, 0);
        window.update(other, reader, sink, 0, 0);
        assertArrayEquals(new float[16], window.lights(other.x() * 16.0, 64, 0));
    }
}
