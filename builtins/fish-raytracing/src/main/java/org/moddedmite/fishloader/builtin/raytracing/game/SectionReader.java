package org.moddedmite.fishloader.builtin.raytracing.game;

import net.minecraft.*;
import org.moddedmite.fishloader.builtin.raytracing.scene.SectionKey;
import org.moddedmite.fishloader.builtin.raytracing.scene.VoxelPage;
import org.moddedmite.fishloader.builtin.raytracing.scene.VoxelShape;
import org.moddedmite.fishloader.builtin.raytracing.scene.VoxelWindow;

record SectionReader(World world, WaterMaterials materials) implements VoxelWindow.Reader {
    private Chunk loaded(int x, int y, int z) {
        var chunk = world.getChunkIfItExists(x, z);
        if (chunk == null || chunk instanceof EmptyChunk || !chunk.isChunkLoaded || chunk.worldObj != world
                || chunk.xPosition != x || chunk.zPosition != z
                || !(chunk instanceof ReceivedSections received) || !received.fish$received(y)) return null;
        return chunk;
    }

    @Override public boolean read(SectionKey key, VoxelPage target) {
        if (key.y() < 0 || key.y() >= 16) return false;
        var chunk = loaded(key.x(), key.y(), key.z());
        if (chunk == null) return false;
        var sections = chunk.getBlockStorageArray();
        if (key.y() >= sections.length) return false;
        var section = sections[key.y()];
        if (section == null) return true;
        for (int y = 0; y < 16; y++)
            for (int z = 0; z < 16; z++)
                for (int x = 0; x < 16; x++) {
                    int id = section.getExtBlockID(x, y, z);
                    if (id == 0) continue;
                    Block block = BlockClassifier.registered(id);
                    if (block == null) continue;
                    if (RayTracingSession.DETAILED && block instanceof BlockLeaves) {
                        target.shape(x, y, z, VoxelShape.LEAVES + (section.getExtBlockMetadata(x, y, z) & 3));
                    } else if (block.isAlwaysSolidOpaqueStandardFormCube()) {
                        if (materials == null) target.occupy(x, y, z);
                        else target.shape(x, y, z, materials.cube(id));
                    } else if (materials != null && block.isWater()) {
                        target.water(x, y, z);
                    } else if (RayTracingSession.DETAILED) {
                        detail(key, section, block, target, x, y, z);
                    }
                }
        return true;
    }

    private void detail(SectionKey key, ExtendedBlockStorage section, Block block, VoxelPage target,
                        int x, int y, int z) {
        int meta = section.getExtBlockMetadata(x, y, z);
        if (block == Block.torchWood) {
            target.torch(x, y, z, meta, Block.lightValue[block.blockID]);
        } else if (block instanceof BlockSlab) {
            target.shape(x, y, z, BlockSlab.isTop(meta) ? VoxelShape.UPPER : VoxelShape.LOWER);
        } else if (block instanceof BlockFence || block instanceof BlockStairs) {
            boolean stairs = block instanceof BlockStairs;
            int east = neighbor(key, section, x + 1, y, z, stairs);
            int west = neighbor(key, section, x - 1, y, z, stairs);
            int south = neighbor(key, section, x, y, z + 1, stairs);
            int north = neighbor(key, section, x, y, z - 1, stairs);
            int shape = stairs ? VoxelShape.stairs(meta, east, west, south, north)
                    : VoxelShape.FENCE | west | east << 1 | north << 2 | south << 3;
            target.shape(x, y, z, shape);
        }
    }

    private int neighbor(SectionKey key, ExtendedBlockStorage section, int x, int y, int z, boolean stairs) {
        if ((x & 15) != x || (z & 15) != z) {
            var chunk = loaded(key.x() + (x >> 4), key.y(), key.z() + (z >> 4));
            section = chunk == null ? null : chunk.getBlockStorageArray()[key.y()];
        }
        if (section == null) return stairs ? -1 : 0;
        var block = BlockClassifier.registered(section.getExtBlockID(x & 15, y, z & 15));
        if (stairs) return block instanceof BlockStairs ? section.getExtBlockMetadata(x & 15, y, z & 15) : -1;
        return block != null && block.connectsWithFence() ? 1 : 0;
    }
}
