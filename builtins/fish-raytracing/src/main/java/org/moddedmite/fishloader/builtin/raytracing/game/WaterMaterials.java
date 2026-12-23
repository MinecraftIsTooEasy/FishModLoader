package org.moddedmite.fishloader.builtin.raytracing.game;

import net.minecraft.Block;
import net.minecraft.Vec3;
import org.moddedmite.fishloader.builtin.raytracing.scene.VoxelShape;

/** Stable IDs in voxel pages. Atlas coordinates refresh independently on texture reload. */
final class WaterMaterials {
    private static final Block[] BLOCKS = {
            Block.waterStill, Block.stone, Block.cobblestone, Block.dirt, Block.grass,
            Block.sand, Block.sandStone, Block.wood, Block.planks, Block.brick,
            Block.stoneBrick, Block.cobblestoneMossy, Block.gravel, Block.oreCoal, Block.glowStone
    };
    private final int[] codes = new int[Block.blocksList.length];
    private final float[] palette = new float[64];

    WaterMaterials() {
        for (int i = 1; i < BLOCKS.length; i++) codes[BLOCKS[i].blockID] = VoxelShape.CUBE + i;
    }

    int cube(int id) { return codes[id]; }

    float[] update(Vec3 sky) {
        for (int i = 0; i < BLOCKS.length; i++) {
            var icon = BLOCKS[i].getIcon(i == 0 ? 1 : 2, 0);
            palette[4 * i] = icon == null ? 0 : icon.getMinU();
            palette[4 * i + 1] = icon == null ? 0 : icon.getMinV();
            palette[4 * i + 2] = icon == null ? 0 : icon.getMaxU();
            palette[4 * i + 3] = icon == null ? 0 : icon.getMaxV();
        }
        palette[60] = (float) sky.xCoord;
        palette[61] = (float) sky.yCoord;
        palette[62] = (float) sky.zCoord;
        return palette;
    }
}
