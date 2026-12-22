package worldprobe;

import net.minecraft.Chunk;
import net.minecraft.EmptyChunk;
import net.minecraft.ExtendedBlockStorage;
import net.minecraft.World;

/** Check the transformed Chunk against raw section storage without registering a chunk in the world. */
public final class BlockIdProbe {
    private BlockIdProbe() {}

    public static void verify(World world) {
        var chunk = new Chunk(world, 0, 0);
        if (new EmptyChunk(world, 0, 0).getBlockID(0, 0, 0) != 0
                || chunk.getBlockID(0, 255, 0) != 0 || chunk.getBlockID(0, 256, 0) != 0)
            throw new AssertionError("Expected air for empty or missing storage");

        var section = new ExtendedBlockStorage(240, false);
        chunk.getBlockStorageArray()[15] = section;
        // Exercise every low byte, with both signs, before allocating a high nibble array.
        for (int i = 0; i < 4096; i++) section.blockLSBArray[i] = (byte) i;
        verifySection(chunk, false);
        // Multiplication by 257 permutes all 4096 IDs and gives neighboring nibbles distinct values.
        var high = section.createBlockMSBArray();
        for (int i = 0; i < 4096; i++) high.set(i & 15, i >> 8, (i >> 4) & 15, (i + (i >> 8)) & 15);
        verifySection(chunk, true);
    }

    private static void verifySection(Chunk chunk, boolean extended) {
        for (int i = 0; i < 4096; i++) {
            int x = i & 15, z = (i >> 4) & 15, y = 240 + (i >> 8);
            int id = extended ? (i * 257) & 4095 : i & 255;
            if (chunk.getBlockID(x, y, z) != id || chunk.getBlockID(x - 32, y, z + 16) != id
                    || chunk.getBlockID(x + 16, y, z - 32) != id
                    || chunk.getBlockIDOptimized(i & 255, y) != id)
                throw new AssertionError("Incorrect block ID at " + x + ", " + y + ", " + z + " expected " + id);
        }
    }
}
