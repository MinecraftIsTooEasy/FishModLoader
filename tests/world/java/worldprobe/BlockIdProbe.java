package worldprobe;

import net.minecraft.Block;
import net.minecraft.BlockConstants;
import net.minecraft.Chunk;
import net.minecraft.EmptyChunk;
import net.minecraft.ExtendedBlockStorage;
import net.minecraft.Icon;
import net.minecraft.Material;
import net.minecraft.World;

/** Check raw section storage and optionally persist two extended IDs in the disposable world. */
public final class BlockIdProbe {
    public static final boolean PERSIST = Boolean.getBoolean("probe.extendedIds");
    private static final int[] IDS = {513, 770};

    private BlockIdProbe() {}

    // Both sides of an integrated game share one registry. Install once before opening the copy.
    public static void install() {
        for (int id : IDS) {
            if (Block.blocksList[id] != null) throw new AssertionError("Test block ID already in use: " + id);
            new Block(id, Material.stone, new BlockConstants()) {
                @Override public Icon getIcon(int face, int metadata) {
                    return Block.stone.getIcon(face, metadata);
                }
            };
        }
    }

    public static void place(World world) {
        for (int i = 0; i < IDS.length; i++) {
            world.setBlock(Scenario.baseX + 15 + i, 148, Scenario.baseZ + 15 + i, IDS[i]);
        }
        checkBoundary(world, "server placement");
    }

    public static void checkBoundary(World world, String stage) {
        for (int i = 0; i < IDS.length; i++) {
            int x = Scenario.baseX + 15 + i, z = Scenario.baseZ + 15 + i;
            int stored = world.getChunkFromBlockCoords(x, z).getBlockID(x & 15, 148, z & 15);
            int actual = world.getBlockId(x, 148, z);
            if (stored != IDS[i] || actual != IDS[i]) {
                throw new AssertionError(stage + " at " + x + "," + z + " expected " + IDS[i]
                        + ", got chunk=" + stored + ", world=" + actual);
            }
        }
        System.out.println("Verified extended block IDs across chunk boundary at " + stage);
    }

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
