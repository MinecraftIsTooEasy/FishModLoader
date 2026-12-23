package org.moddedmite.fishloader.builtin.raytracing.scene;

import java.util.Arrays;

/** Sparse per-section flame positions. Rebuild only on page publication, select in camera-local coordinates. */
final class TorchLights {
    private final int[][] sources = new int[512][];
    private final float[] active = new float[16];
    private final double[] distances = new double[4];

    void publish(int slot, VoxelPage page) {
        sources[slot] = page == null || page.count == 0 ? null : Arrays.copyOf(page.torches, page.count);
    }

    float[] select(SectionKey[] keys, SectionKey center, double x, double y, double z) {
        Arrays.fill(active, 0);
        Arrays.fill(distances, 24 * 24);
        x -= center.x() * 16.0;
        y -= center.y() * 16.0;
        z -= center.z() * 16.0;
        for (int slot = 0; slot < keys.length; slot++) {
            if (sources[slot] == null) continue;
            var key = keys[slot];
            if (Math.abs(key.x() - center.x()) > 2 || Math.abs(key.y() - center.y()) > 2
                    || Math.abs(key.z() - center.z()) > 2) continue;
            for (int source : sources[slot]) {
                int mount = source >> 12 & 7;
                float px = 16 * (key.x() - center.x()) + (source & 15) + .5f;
                float py = 16 * (key.y() - center.y()) + (source >> 8 & 15) + .625f;
                float pz = 16 * (key.z() - center.z()) + (source >> 4 & 15) + .5f;
                if (mount >= 1 && mount <= 4) {
                    py += .2f;
                    if (mount <= 2) px += mount == 1 ? -.25f : .25f;
                    else pz += mount == 3 ? -.25f : .25f;
                }
                double dx = px - x, dy = py - y, dz = pz - z;
                double d = dx * dx + dy * dy + dz * dz;
                if (d >= distances[3]) continue;
                int i = 3;
                while (i > 0 && d < distances[i - 1]) {
                    distances[i] = distances[i - 1];
                    System.arraycopy(active, 4 * (i - 1), active, 4 * i, 4);
                    i--;
                }
                distances[i] = d;
                active[4 * i] = px;
                active[4 * i + 1] = py;
                active[4 * i + 2] = pz;
                active[4 * i + 3] = source >>> 16;
            }
        }
        return active;
    }
}
