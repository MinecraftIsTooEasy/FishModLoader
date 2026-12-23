package org.moddedmite.fishloader.builtin.raytracing.scene;

import java.util.BitSet;

/** One instance per world and render session. Only coordinate notifications may arrive off-thread. */
public final class VoxelWindow {
    @FunctionalInterface public interface Reader {
        boolean read(SectionKey key, VoxelPage target);
    }
    @FunctionalInterface public interface Sink {
        void put(int x, int y, int z, int[] words);
    }

    private final SectionKey[] keys = new SectionKey[512];
    private final long[] revisions = new long[512];
    private final BitSet invalid = new BitSet(512);
    private final DirtySections dirty = new DirtySections();
    private final VoxelPage scratch;
    private final TorchLights lights;
    private SectionKey center;
    private int audit;

    public VoxelWindow() { this(false); }

    public VoxelWindow(boolean detailed) {
        scratch = new VoxelPage(detailed);
        lights = detailed ? new TorchLights() : null;
    }

    public float[] lights(double x, double y, double z) {
        return lights.select(keys, center, x, y, z);
    }

    private synchronized void move(SectionKey next) {
        if (next.equals(center)) return;
        center = next;
        for (int y = next.y() - 4; y < next.y() + 4; y++)
            for (int z = next.z() - 4; z < next.z() + 4; z++)
                for (int x = next.x() - 4; x < next.x() + 4; x++) {
                    var key = new SectionKey(x, y, z);
                    int slot = key.slot();
                    if (key.equals(keys[slot])) continue;
                    keys[slot] = key;
                    revisions[slot]++;
                    invalid.set(slot);
                    dirty.replace(slot);
                }
    }

    public synchronized void changed(int x, int z, int mask, boolean edit) {
        if (center == null || x < center.x() - 4 || x >= center.x() + 4
                || z < center.z() - 4 || z >= center.z() + 4) return;
        for (int y = Math.max(0, center.y() - 4); y < Math.min(16, center.y() + 4); y++) {
            if ((mask & (1 << y)) == 0) continue;
            int slot = new SectionKey(x, y, z).slot();
            revisions[slot]++;
            invalid.set(slot);
            dirty.mark(slot, edit);
        }
    }

    synchronized int pending() { return dirty.size(); }

    private void invalidate(Sink sink) {
        for (int i = invalid.nextSetBit(0); i >= 0; i = invalid.nextSetBit(i + 1)) {
            var key = keys[i];
            if (lights != null) lights.publish(i, null);
            sink.put(key.x(), key.y(), key.z(), null);
        }
        invalid.clear();
    }

    /** Unknown pages stay invalid until a load/fill notification or an idle audit. */
    public int update(SectionKey next, Reader reader, Sink sink, int limit, long nanos) {
        move(next);
        synchronized (this) {
            invalidate(sink);
            if (dirty.size() == 0) dirty.mark(audit++ & 511, false);
        }
        long start = System.nanoTime();
        int reads = 0;
        while (reads < limit) {
            int slot;
            long revision;
            SectionKey key;
            synchronized (this) {
                slot = dirty.take(keys, center);
                if (slot < 0) break;
                revision = revisions[slot];
                key = keys[slot];
            }
            scratch.clear();
            boolean valid = reader.read(key, scratch);
            synchronized (this) {
                if (revision == revisions[slot]) {
                    invalid.clear(slot);
                    if (lights != null) lights.publish(slot, valid ? scratch : null);
                    sink.put(key.x(), key.y(), key.z(), valid ? scratch.words : null);
                }
            }
            reads++;
            if (System.nanoTime() - start >= nanos) break;
        }
        synchronized (this) {
            // A notification racing the read must also retire any previously published page.
            invalidate(sink);
        }
        return reads;
    }
}
