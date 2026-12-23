package worldprobe;

import net.minecraft.Block;
import net.minecraft.EntityLivingBase;
import net.minecraft.EntityRenderer;
import net.minecraft.WorldClient;

/** Client-only geometry in the benchmark's disposable world. Keep the camera fixed between captures. */
public final class ShadowScene {
    private static final boolean GI = "gi".equals(System.getProperty("probe.route"));
    private static final boolean WATER = "water".equals(System.getProperty("probe.route"));
    private static final boolean TORCHES = "torches".equals(System.getProperty("probe.route"));
    private static final boolean LIGHTING = TORCHES || "lighting".equals(System.getProperty("probe.route"));
    public static final boolean ENABLED = GI || WATER || LIGHTING || "shadow".equals(System.getProperty("probe.route"));
    private static int x, y, z;

    public static void frame(WorldClient world, EntityLivingBase view, int frame) {
        long time = 1500;
        if (frame >= 420 && frame < 490) time = 10500;
        if (frame >= 490 && frame < 550) time = 18000;
        if (LIGHTING) time = frame >= 330 && (TORCHES || frame < 550) ? 18000 : 1500;
        world.setTotalWorldTime(time);
        if (frame == 100) {
            x = (int) Math.floor(view.posX);
            y = Math.min(235, (int) Math.floor(view.posY) + 24);
            z = (int) Math.floor(view.posZ);
            for (int dx = -13; dx <= 13; dx++)
                for (int dz = 0; dz <= 18; dz++) {
                    var chunk = world.getChunkIfItExists((x + dx) >> 4, (z + dz) >> 4);
                    if (chunk == null || chunk.isEmpty() || !world.isAirBlock(x + dx, y, z + dz))
                        throw new AssertionError("Shadow fixture requires loaded open sky above the player");
                    world.setBlock(x + dx, y, z + dz, Block.sandStone.blockID, 0, 2);
                }
            if (!LIGHTING && !WATER && !GI) pillar(world, 2, 9, 5, true);
        }
        if (GI) {
            if (frame == 100 || frame == 240 || frame == 330) {
                // A low wall shades the floor while sunlight still reaches the taller brick wall.
                for (int dz = 4; dz <= 15; dz++) {
                    if (frame == 100)
                        for (int dx = -4; dx <= 4; dx++)
                            world.setBlock(x + dx, y, z + dz, Block.stone.blockID, 0, 2);
                    for (int dy = 1; dy <= 4; dy++) {
                        int id = frame == 240 ? 0 : Block.brick.blockID;
                        world.setBlock(x - 3, y + dy, z + dz, id, 0, 2);
                        if (dy <= 2) world.setBlock(x + 3, y + dy, z + dz, id, 0, 2);
                    }
                }
            }
            if (frame == 490 || frame == 550)
                world.setBlock(x - 2, y + 1, z + 9, frame == 490 ? Block.torchWood.blockID : 0, 5, 2);
            return;
        }
        if (WATER) {
            if (frame == 100) {
                for (int dx = -12; dx <= 12; dx++)
                    for (int dz = 1; dz <= 17; dz++)
                        world.setBlock(x + dx, y + 1, z + dz, Block.waterStill.blockID, 0, 2);
                pillar(world, -5, 14, 6, true);
            }
            if (frame == 100 || frame == 240 || frame == 330)
                for (int dy = 1; dy <= 9; dy++)
                    for (int dx = 1; dx <= 3; dx++)
                        world.setBlock(x + dx, y + dy, z + 13, frame == 240
                                ? (dy == 1 ? Block.waterStill.blockID : 0) : Block.brick.blockID, 0, 2);
            return;
        }
        if (LIGHTING) {
            lighting(world, frame);
            return;
        }
        if (frame == 240) pillar(world, 2, 9, 5, false);
        if (frame == 330) pillar(world, 12, 5, 9, true);
        if (frame == 420) {
            pillar(world, 12, 5, 9, false);
            pillar(world, 2, 9, 5, true);
        }
        if (frame == 490) world.setBlock(x - 2, y + 1, z + 9, Block.torchWood.blockID, 5, 2);
        if (frame == 550) world.setBlock(x - 2, y + 1, z + 9, 0, 0, 2);
    }

    private static void lighting(WorldClient world, int frame) {
        if (TORCHES && frame == 550) {
            for (int dx : new int[]{-3, 3})
                for (int dz : new int[]{6, 12})
                    world.setBlock(x + dx, y + 1, z + dz, Block.torchWood.blockID, 5, 2);
            for (int i = 7; i <= 11; i++)
                world.setBlock(x, y + 1, z + i, Block.fence.blockID, 0, 2);
            return;
        }
        if (frame == 100 || frame == 240 || frame == 330 || frame == 550) {
            boolean day = frame != 330;
            int flip = frame == 240 ? 1 : 0;
            world.setBlock(x + 2, y + 2, z + 6, day ? Block.stoneSingleSlab.blockID : 0, flip * 8, 2);
            world.setBlock(x + 2, y + 2, z + 8, day ? Block.stairsCobblestone.blockID : 0, 2 + flip, 2);
            for (int i = 10; i < 13; i++)
                world.setBlock(x + 2, y + 2, z + i, day ? Block.fence.blockID : 0, 0, 2);
            world.setBlock(x + 2, y + 2, z + 14, day ? Block.leaves.blockID : 0, day ? 4 : 0, 2);
        }
        if (frame == 330 || frame == 420 || frame == 550)
            for (int i = 8; i <= 10; i++)
                world.setBlock(x, y + 1, z + i, frame == 330 ? Block.fence.blockID : 0, 0, 2);
        if (frame == 330 || frame == 490)
            world.setBlock(x + 2, y + 1, z + 9, frame == 330 ? Block.torchWood.blockID : 0, 5, 2);
    }

    private static void pillar(WorldClient world, int dx, int dz, int height, boolean build) {
        for (int h = 1; h <= height; h++)
            for (int i = 0; i < 2; i++)
                for (int j = 0; j < 2; j++)
                    world.setBlock(x + dx + i, y + h, z + dz + j, build ? Block.stone.blockID : 0, 0, 2);
    }

    public static boolean capture(int frame) {
        return frame == 200 || frame == 300 || frame == 390 || frame == 465 || frame == 535 || (TORCHES && frame == 590);
    }

    public static void render(EntityLivingBase view, EntityRenderer renderer) {
        double savedX = view.posX, prevX = view.prevPosX, lastX = view.lastTickPosX;
        double savedY = view.posY, prevY = view.prevPosY, lastY = view.lastTickPosY;
        double savedZ = view.posZ, prevZ = view.prevPosZ, lastZ = view.lastTickPosZ;
        float yaw = view.rotationYaw, prevYaw = view.prevRotationYaw;
        float pitch = view.rotationPitch, prevPitch = view.prevRotationPitch;
        try {
            view.posX = view.prevPosX = view.lastTickPosX = x + .5;
            view.posY = view.prevPosY = view.lastTickPosY = y + (WATER ? 3 : GI ? 4 : 6);
            view.posZ = view.prevPosZ = view.lastTickPosZ = z + .5;
            view.rotationYaw = view.prevRotationYaw = 0;
            view.rotationPitch = view.prevRotationPitch = WATER ? 10 : GI ? 18 : 25;
            renderer.updateCameraAndRender(0); // Hold the sun angle fixed across runs.
        } finally {
            view.posX = savedX; view.prevPosX = prevX; view.lastTickPosX = lastX;
            view.posY = savedY; view.prevPosY = prevY; view.lastTickPosY = lastY;
            view.posZ = savedZ; view.prevPosZ = prevZ; view.lastTickPosZ = lastZ;
            view.rotationYaw = yaw; view.prevRotationYaw = prevYaw;
            view.rotationPitch = pitch; view.prevRotationPitch = prevPitch;
        }
    }
}
