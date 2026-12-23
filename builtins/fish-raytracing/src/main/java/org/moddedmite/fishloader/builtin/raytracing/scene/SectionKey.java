package org.moddedmite.fishloader.builtin.raytracing.scene;

public record SectionKey(int x, int y, int z) {
    public static SectionKey at(double x, double y, double z) {
        return new SectionKey((int) Math.floor(x / 16), (int) Math.floor(y / 16), (int) Math.floor(z / 16));
    }

    int slot() {
        return (x & 7) | ((z & 7) << 3) | ((y & 7) << 6);
    }

    int distanceSquared(SectionKey other) {
        int dx = x - other.x, dy = y - other.y, dz = z - other.z;
        return dx * dx + dy * dy + dz * dz;
    }
}
