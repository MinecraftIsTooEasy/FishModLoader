package org.moddedmite.fishloader.builtin.raytracing.scene;

import java.util.Arrays;
import java.util.BitSet;
import java.util.ArrayList;
import java.util.List;

/** Complete cubes only. Cache faces in section-local coordinates so a camera move needs no remeshing. */
public final class SectionSurface implements VoxelWindow.Sink {
    private final SectionKey[] keys = new SectionKey[512];
    private final int[][] pages = new int[512][];
    private final float[][] meshes = new float[512][];
    private final BitSet dirty = new BitSet(512);

    // Dirty slots may remain deferred outside the sun's reach or after hitting the budget.
    private boolean changed;

    public boolean changed() { return changed; }

    /** Detailed occupancy is a conservative hull. Shader-side checks resolve cutouts and partial cells. */
    public void detailed(int x, int y, int z, int[] words) {
        put(x, y, z, words == null ? null : Arrays.copyOf(words, 128));
    }

    @Override public void put(int x, int y, int z, int[] words) {
        if (words != null && words.length != 128)
            throw new IllegalArgumentException("Expected a full-block occupancy page");
        SectionKey key = new SectionKey(x, y, z);
        int slot = key.slot();
        if (key.equals(keys[slot]) && Arrays.equals(words, pages[slot])) return;
        changed = true;
        keys[slot] = key;
        pages[slot] = words == null ? null : words.clone();
        // Opposite edges alias the same slots when the window moves by eight sections.
        dirty.set(slot);
        for (int sign = -1; sign <= 1; sign += 2) {
            dirty.set(new SectionKey(x + sign, y, z).slot());
            dirty.set(new SectionKey(x, y + sign, z).slot());
            dirty.set(new SectionKey(x, y, z + sign).slot());
        }
    }

    private boolean solid(SectionKey section, int x, int y, int z) {
        int slot = section.slot();
        if (((x | y | z) & ~15) != 0) {
            var other = new SectionKey(section.x() + (x >> 4), section.y() + (y >> 4), section.z() + (z >> 4));
            slot = other.slot();
            if (!other.equals(keys[slot])) return false;
        }
        int bit = (x & 15) | (z & 15) << 4 | (y & 15) << 8;
        return pages[slot] != null && (pages[slot][bit >>> 5] & (1 << (bit & 31))) != 0;
    }

    private float[] build(int slot) {
        var key = keys[slot];
        var out = new Vertices();
        for (int i = 0; i < 128; i++) {
            for (int bits = pages[slot][i]; bits != 0; bits &= bits - 1) {
                int bit = 32 * i + Integer.numberOfTrailingZeros(bits);
                int x = bit & 15, y = bit >> 8, z = bit >> 4 & 15;
                for (int axis = 0; axis < 3; axis++) for (int side = -1; side <= 1; side += 2) {
                    if (!solid(key, x + (axis == 0 ? side : 0), y + (axis == 1 ? side : 0), z + (axis == 2 ? side : 0)))
                        out.face(x, y, z, axis, side, 1);
                }
            }
        }
        return out.finish();
    }

    /** Vertex arrays are immutable after publication. Identity is the cache key for native geometry. */
    public record Instance(float[] xyz, int x, int y, int z) {}

    public record Mesh(List<Instance> instances, int solidInstances, int rebuilt) {
        public Mesh {
            instances = List.copyOf(instances);
            if (solidInstances < 0 || solidInstances > instances.size()) throw new IllegalArgumentException();
        }

        public int solidTriangles() { return count(solidInstances); }
        public int triangles() { return count(instances.size()); }

        private int count(int end) {
            int total = 0;
            for (int i = 0; i < end; i++) total += instances.get(i).xyz().length / 9;
            return total;
        }
    }

    private static final float[] UNKNOWN = unknownBox();

    private static float[] unknownBox() {
        var out = new Vertices();
        for (int axis = 0; axis < 3; axis++) for (int side = -1; side <= 1; side += 2)
            out.face(0, 0, 0, axis, side, 16);
        return out.finish();
    }

    private static Instance instance(float[] data, SectionKey key, SectionKey origin) {
        return new Instance(data, 16 * (key.x() - origin.x()), 16 * (key.y() - origin.y()), 16 * (key.z() - origin.z()));
    }

    /** Rays start in known air. Unknown sections share one box, after all solid instances. */
    public Mesh snapshot(SectionKey origin) { return snapshot(origin, Integer.MAX_VALUE, false); }

    /** Reflected rays can travel in either Z direction. Keep the whole window for secondary rays. */
    public Mesh snapshot(SectionKey origin, int triangleBudget) {
        return snapshot(origin, triangleBudget, false);
    }

    /** Only for the game's upward sun in the XY plane. Receivers and rays each reach 24 blocks. */
    public Mesh sunSnapshot(SectionKey origin, int triangleBudget) {
        return snapshot(origin, triangleBudget, true);
    }

    private static boolean reachable(SectionKey key, SectionKey origin) {
        // Minimum distance between section boxes, allowing for receiver snapping and ray bias.
        int dx = Math.max(0, Math.abs(key.x() - origin.x()) - 1);
        int dy = Math.max(0, Math.abs(key.y() - origin.y()) - 1);
        int dz = Math.max(0, Math.abs(key.z() - origin.z()) - 1);
        if (dz > 1 || (key.y() < origin.y() && dy > 1)) return false;
        return dx <= 3 && dy <= 3 && dx * dx + dy * dy + dz * dz <= 9;
    }

    private Mesh snapshot(SectionKey origin, int triangleBudget, boolean sun) {
        changed = false;
        var instances = new ArrayList<Instance>();
        int remaining = triangleBudget;
        int rebuilt = 0;
        for (int i = 0; i < keys.length; i++) {
            if (keys[i] == null || (sun && !reachable(keys[i], origin))) continue;
            if (dirty.get(i)) {
                float[] next = pages[i] == null ? null : build(i);
                // Invalidating a neighbour or rereading an identical page need not rebuild its BLAS.
                if (!Arrays.equals(next, meshes[i])) meshes[i] = next;
                if (next != null) rebuilt++;
                dirty.clear(i);
            }
            if (meshes[i] != null && meshes[i].length != 0) {
                if ((remaining -= meshes[i].length / 9) < 0) return null;
                instances.add(instance(meshes[i], keys[i], origin));
            }
        }
        int solid = instances.size();
        for (int i = 0; i < keys.length; i++) {
            if (keys[i] == null || pages[i] != null || (sun && !reachable(keys[i], origin))) continue;
            if ((remaining -= UNKNOWN.length / 9) < 0) return null;
            instances.add(instance(UNKNOWN, keys[i], origin));
        }
        return new Mesh(instances, solid, rebuilt);
    }

    private static final class Vertices {
        private static final int[] ORDER = {0, 1, 3, 0, 3, 2};
        float[] data = new float[0];
        int size;

        private void ensure(int extra) {
            if (size + extra > data.length) data = Arrays.copyOf(data, Math.max(size + extra, data.length * 2));
        }

        void face(int x, int y, int z, int axis, int side, int extent) {
            ensure(18);
            int base = side > 0 ? 1 << axis : 0;
            int u = 1 << ((axis + (side > 0 ? 1 : 2)) % 3);
            int v = 1 << ((axis + (side > 0 ? 2 : 1)) % 3);
            for (int corner : ORDER) {
                int mask = base | (corner & 1) * u | (corner >> 1) * v;
                data[size++] = x + (mask & 1) * extent;
                data[size++] = y + ((mask >> 1) & 1) * extent;
                data[size++] = z + ((mask >> 2) & 1) * extent;
            }
        }

        float[] finish() { return Arrays.copyOf(data, size); }
    }
}
