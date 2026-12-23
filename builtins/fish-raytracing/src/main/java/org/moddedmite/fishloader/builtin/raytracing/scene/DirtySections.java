package org.moddedmite.fishloader.builtin.raytracing.scene;

/** One pending request per ring slot. Prefer edits, with every eighth read reserved for the oldest. */
final class DirtySections {
    private final long[] queued = new long[512];
    private final boolean[] edits = new boolean[512];
    private long sequence;
    private int reads;
    private int count;

    int size() { return count; }

    void mark(int slot, boolean edit) {
        if (queued[slot] == 0) {
            queued[slot] = ++sequence;
            count++;
        }
        edits[slot] |= edit;
    }

    void replace(int slot) {
        edits[slot] = false;
        mark(slot, false);
    }

    int take(SectionKey[] keys, SectionKey center) {
        if (count == 0) return -1;
        boolean oldest = (++reads & 7) == 0;
        int best = -1;
        long score = Long.MAX_VALUE;
        for (int i = 0; i < queued.length; i++) {
            if (queued[i] == 0) continue;
            long priority = oldest ? queued[i] : keys[i].distanceSquared(center) + (edits[i] ? 0 : 64);
            if (priority < score) {
                best = i;
                score = priority;
            }
        }
        queued[best] = 0;
        edits[best] = false;
        count--;
        return best;
    }
}
