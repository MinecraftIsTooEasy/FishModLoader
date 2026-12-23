package org.moddedmite.fishloader.builtin.raytracing.scene;

import java.util.Arrays;

/** Reusable scratch page, copied by the sink before the next read. */
public final class VoxelPage {
    final int[] words;
    int[] torches = new int[8];
    int count;

    VoxelPage() { this(false); }

    VoxelPage(boolean detailed) {
        words = new int[detailed ? 128 + 1024 : 128];
    }

    public void torch(int x, int y, int z, int mount, int level) {
        if (level <= 0) return;
        if (count == torches.length) torches = Arrays.copyOf(torches, count * 2);
        torches[count++] = x | z << 4 | y << 8 | (mount & 7) << 12 | level << 16;
    }

    public void shape(int x, int y, int z, int code) {
        occupy(x, y, z);
        material(x, y, z, code);
    }

    public void water(int x, int y, int z) {
        material(x, y, z, VoxelShape.WATER);
    }

    private void material(int x, int y, int z, int code) {
        int bit = x | z << 4 | y << 8;
        words[128 + (bit >>> 2)] |= code << ((bit & 3) * 8);
    }

    void clear() {
        count = 0;
        Arrays.fill(words, 0);
    }

    public void occupy(int x, int y, int z) {
        int bit = x | z << 4 | y << 8;
        words[bit >>> 5] |= 1 << (bit & 31);
    }
}
