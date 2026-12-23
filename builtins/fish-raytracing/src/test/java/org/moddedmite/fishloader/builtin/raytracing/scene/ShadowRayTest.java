package org.moddedmite.fishloader.builtin.raytracing.scene;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ShadowRayTest {
    @Test void followsSunQuadAndFadesAtHorizonAndInRain() {
        var morning = Sunlight.at(Math.PI * 1.875, 0);
        var afternoon = Sunlight.at(Math.PI * .125, 0);
        assertTrue(morning.x() > 0 && afternoon.x() < 0);
        assertEquals(morning.y(), afternoon.y());
        assertEquals(.6f, Sunlight.at(0, 0).strength());
        assertEquals(.3f, Sunlight.at(0, .5f).strength());
        assertEquals(.3f, Sunlight.at(Math.acos(.075), 0).strength(), .00001);
        assertNull(Sunlight.at(0, 1));
        assertNull(Sunlight.at(Math.PI, 0));
        assertNull(Sunlight.at(Double.NaN, 0));
    }

    // Independent ray/box oracle for the XY-plane GPU vectors in TerrainLightingProbe.
    // The projected ray starts at (8.5, 15 + bias). A tangent point has zero interior length.
    private static double hit(Sunlight sun, int x, int y) {
        double enter = Math.max(0, (y - 15.002) / sun.y());
        double exit = Math.min(24, (y + 1 - 15.002) / sun.y());
        if (sun.x() == 0) {
            if (x != 8) return -1;
        } else {
            double a = (x - 8.5) / sun.x();
            double b = (x + 1 - 8.5) / sun.x();
            enter = Math.max(enter, Math.min(a, b));
            exit = Math.min(exit, Math.max(a, b));
        }
        return enter < exit ? enter : -1;
    }

    @Test void noonCrossesPageWithoutSelfShadow() {
        var noon = Sunlight.at(0, 0);
        assertEquals(-1, hit(noon, 8, 14));
        assertEquals(2.998, hit(noon, 8, 18), 1e-5);
        assertEquals(-1, hit(noon, 9, 18));
    }

    @Test void obliqueRaysCrossSectionsAndFadeOverLastFourBlocks() {
        var morning = Sunlight.at(-Math.atan2(4, 3), 0);
        var afternoon = Sunlight.at(Math.atan2(4, 3), 0);
        assertEquals(10.625, hit(morning, 17, 21), 1e-5);
        assertEquals(10.625, hit(afternoon, -1, 21), 1e-5);
        assertEquals(-1, hit(afternoon, 17, 21));
        assertEquals(-1, hit(morning, 29, 30));
        double t = hit(morning, 26, 28);
        assertEquals(21.875, t, 1e-5);
        double u = (t - 20) / 4;
        double weight = morning.strength() * (1 - u * u * (3 - 2 * u));
        assertEquals(0xd5, Math.round(255 - weight * (255 - 128)));
        assertEquals(0xc0, Math.round(255 - weight * (255 - 64)));
        assertEquals(0xb6, Math.round(255 - weight * (255 - 32)));
    }
}
