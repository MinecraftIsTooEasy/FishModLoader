package worldprobe;

import net.minecraft.Block;
import net.minecraft.WorldRenderer;

/** Test-only optimistic ceiling: credit the entire original build even for a zero-cost prefetch. */
public final class MeshCoverage {
    static int selected, eligible;
    static long selectedNanos, eligibleNanos, inspectNanos;

    static void reset() {
        selected = eligible = 0;
        selectedNanos = eligibleNanos = inspectNanos = 0;
    }

    public static void measure(WorldRenderer section, long duration) {
        selected++;
        selectedNanos += duration;
        long start = System.nanoTime();
        if (couldBuild(section)) {
            eligible++;
            eligibleNanos += duration;
        }
        inspectNanos += System.nanoTime() - start;
    }

    static boolean couldBuild(WorldRenderer r) {
        if (!r.tileEntityRenderers.isEmpty()) return false;
        var chunk = r.worldObj.getChunkFromBlockCoordsIfItExists(r.posXPlus, r.posZPlus);
        if (chunk == null || r.posYPlus < 0 || r.posYPlus >= 256) return false;
        int base = r.posYPlus - 8;
        // Full IDs, including the high nibble. Allow every solid opaque cube, ignoring
        // light, resource, neighbor and mod constraints to overestimate possible savings.
        for (int i = 0; i < 4096; i++) {
            int id = chunk.getBlockID(i & 15, base + (i >> 8), (i >> 4) & 15);
            if (id == 0) continue;
            var block = Block.blocksList[id];
            if (block == null || !block.is_always_solid_opaque_standard_form_cube) return false;
        }
        return true;
    }
}
