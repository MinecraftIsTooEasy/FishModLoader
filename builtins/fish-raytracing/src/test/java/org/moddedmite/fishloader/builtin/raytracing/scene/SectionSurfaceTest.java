package org.moddedmite.fishloader.builtin.raytracing.scene;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SectionSurfaceTest {
    private final SectionSurface surface = new SectionSurface();
    private final SectionKey center = new SectionKey(-1, 5, 0);

    @Test void sharedFaceRetiresAndReturnsAcrossBoundary() {
        var scratch = new VoxelPage();
        scratch.occupy(15, 15, 15);
        surface.put(-1, 5, 0, scratch.words);
        scratch.clear();
        scratch.occupy(0, 15, 15);
        surface.put(0, 5, 0, scratch.words);
        var joined = surface.snapshot(center);
        assertEquals(20, joined.triangles());
        assertEquals(2, joined.rebuilt());
        surface.put(0, 5, 0, scratch.words);
        assertEquals(0, surface.snapshot(center).rebuilt());
        surface.put(0, 5, 0, null);
        var unloaded = surface.snapshot(center);
        assertEquals(12, unloaded.solidTriangles());
        assertEquals(24, unloaded.triangles());
        assertEquals(1, unloaded.rebuilt());
        surface.put(0, 5, 0, new int[128]);
        assertEquals(12, surface.snapshot(center).triangles());
    }

    @Test void slotReuseChecksCoordinatesAndRebasesWithoutRebuilding() {
        var scratch = new VoxelPage();
        scratch.occupy(15, 0, 0);
        surface.put(-1, 5, 0, scratch.words);
        scratch.clear();
        scratch.occupy(0, 0, 0);
        surface.put(8, 5, 0, scratch.words);
        var far = surface.snapshot(center);
        assertEquals(24, far.triangles());
        var moved = surface.snapshot(new SectionKey(0, 5, 0));
        assertEquals(0, moved.rebuilt());
        for (int i = 0; i < far.instances().size(); i++) {
            var a = far.instances().get(i);
            var b = moved.instances().get(i);
            assertSame(a.xyz(), b.xyz());
            assertEquals(a.x() - 16, b.x());
        }
        assertThrows(IllegalArgumentException.class, () -> surface.put(0, 0, 0, new VoxelPage(true).words));
    }

    @Test void immutableGenerationsAndSharedUnknownBox() {
        var page = new VoxelPage();
        page.occupy(7, 7, 7);
        surface.put(-1, 5, 0, page.words);
        var known = surface.snapshot(center);
        surface.put(-2, 5, 0, null);
        surface.put(-1, 6, 0, null);
        var partial = surface.snapshot(center);
        assertEquals(1, partial.solidInstances());
        assertEquals(3, partial.instances().size());
        assertSame(known.instances().getFirst().xyz(), partial.instances().getFirst().xyz());
        assertSame(partial.instances().get(1).xyz(), partial.instances().get(2).xyz());
        page.occupy(7, 8, 7);
        surface.put(-1, 5, 0, page.words);
        var edited = surface.snapshot(center);
        assertNotSame(known.instances().getFirst().xyz(), edited.instances().getFirst().xyz());
        assertEquals(20, edited.solidTriangles());
        assertEquals(12, known.solidTriangles());
        assertThrows(UnsupportedOperationException.class, () -> known.instances().clear());
    }

    @Test void budgetIncludesUnknownBoxesAndRetriesAfterEdits() {
        var page = new VoxelPage(true);
        page.occupy(7, 7, 7);
        surface.detailed(-1, 5, 0, page.words);
        surface.detailed(0, 5, 0, null);
        assertNull(surface.sunSnapshot(center, 23));
        assertFalse(surface.changed());
        assertEquals(24, surface.sunSnapshot(center, 24).triangles());
        surface.detailed(0, 5, 0, page.words);
        assertNull(surface.sunSnapshot(center, 11));
        assertFalse(surface.changed());
        surface.detailed(0, 5, 0, new int[1152]);
        assertTrue(surface.changed());
        assertEquals(12, surface.sunSnapshot(center, 12).triangles());
    }

    @Test void sunDefersUnreachablePagesUntilCameraMoves() {
        var page = new VoxelPage();
        page.occupy(7, 7, 7);
        surface.put(-1, 5, 3, page.words);
        surface.put(-1, 2, 0, null);
        surface.put(-1, 8, 0, page.words);
        assertEquals(12, surface.sunSnapshot(center, 12).triangles());
        assertFalse(surface.changed());
        // A water reflection can travel along Z into the section that sunlight cannot reach.
        assertNull(surface.snapshot(center, 35));
        assertEquals(36, surface.snapshot(center, 36).triangles());
        assertEquals(24, surface.sunSnapshot(new SectionKey(-1, 5, 1), 24).solidTriangles());
        assertEquals(36, surface.snapshot(center).triangles());
    }

    @Test void allSixFacesHaveOutwardWinding() {
        var page = new VoxelPage();
        page.occupy(3, 7, 11);
        surface.put(-1, 5, 0, page.words);
        var mesh = surface.snapshot(center);
        assertEquals(12, mesh.triangles());
        var p = mesh.instances().getFirst().xyz();
        for (int i = 0; i < p.length; i += 9) {
            float dot = 0;
            for (int a = 0; a < 3; a++) {
                int b = i + (a + 1) % 3, c = i + (a + 2) % 3;
                float normal = (p[b+3]-p[b]) * (p[c+6]-p[c]) - (p[b+6]-p[b]) * (p[c+3]-p[c]);
                dot += normal * (p[i+a] - (3.5f + 4*a));
            }
            assertEquals(.5f, dot);
        }
    }
}
