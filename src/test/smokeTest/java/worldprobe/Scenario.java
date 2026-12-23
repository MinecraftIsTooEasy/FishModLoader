package worldprobe;

import net.minecraft.*;
import net.minecraft.server.MinecraftServer;

import java.nio.file.Files;
import java.nio.file.Path;
import java.io.IOException;
import javax.imageio.ImageIO;

/** Only loaded by the isolated test mod. Mutate the world exclusively on the server thread. */
public final class Scenario {
    public static final boolean STRESS = Boolean.getBoolean("probe.stress");
    public static final boolean TERRAIN_ONLY = Boolean.getBoolean("probe.terrainOnly");
    public static volatile int requested, completed;
    public static volatile boolean movePlayer;
    private static int travelTicks;
    private static double originX, originZ;
    public static int baseX, baseZ;

    public static void checkScreenshots() throws IOException {
        try (var files = Files.list(Path.of("screenshots"))) {
            var shots = files.filter(f -> f.toString().endsWith(".png")).sorted().toList();
            if (shots.size() != 6) throw new AssertionError("Missing world screenshots " + shots);
            for (var file : shots) {
                var image = ImageIO.read(file.toFile());
                var colors = new java.util.HashSet<Integer>();
                // Exclude the debug overlay, chat and hotbar.
                for (int y = image.getHeight()/6; y < image.getHeight()*3/5; y += 4)
                    for (int x = image.getWidth()/8; x < image.getWidth()*7/8; x += 4)
                        colors.add(image.getRGB(x, y));
                if (colors.size() < 16) throw new AssertionError("Empty world frame " + file);
            }
        }
    }

    public static void tick(MinecraftServer server) {
        // Keep random mob attacks from interrupting a long benchmark on its disposable copy.
        if (TERRAIN_ONLY) {
            var players = server.getConfigurationManager().playerEntityList;
            if (players.isEmpty()) return;
            var player = (ServerPlayer) players.getFirst();
            player.capabilities.disableDamage = true;
            // Move the actual server player through chunk boundaries on the disposable save.
            if (movePlayer) {
                if (travelTicks == 0) {
                    originX = player.posX;
                    originZ = player.posZ;
                }
                double phase = (travelTicks++ % 200) / 200.0;
                player.playerNetServerHandler.setPlayerLocation(
                        originX + 32 - 128 * Math.abs(phase - .5), 150, originZ, 0, 45);
            }
            return;
        }
        int step = requested;
        if (step == completed) return;
        var players = server.getConfigurationManager();
        if (players.playerEntityList.isEmpty()) return;
        var player = (ServerPlayer) players.playerEntityList.getFirst();
        switch (step) {
            case 1 -> {
                World world = player.worldObj;
                BlockIdProbe.verify(world);
                baseX = (int)Math.floor(player.posX / 16) * 16;
                baseZ = (int)Math.floor(player.posZ / 16) * 16;
                if (BlockIdProbe.PERSIST) BlockIdProbe.place(world);
                // A checkerboard straddles both X and Z chunk boundaries at 16.
                for (int x = 8; x <= 23; x++) for (int z = 9; z <= 24; z++) {
                    world.setBlock(baseX + x, 149, baseZ + z, ((x + z) % 2 == 0 ? Block.stone : Block.planks).blockID);
                }
                for (int x = 11; x < 15; x++) for (int y = 149; y < 154; y++) {
                    if (x == 11 || x == 14 || y == 149 || y == 153)
                        world.setBlock(baseX + x, y, baseZ + 20, Block.obsidian.blockID);
                }
                Block.portal.tryToCreatePortal(world, baseX + 12, 150, baseZ + 20);
                for (int y = 150; y <= 151; y++) {
                    world.setBlock(baseX + 15, y, baseZ + 17, Block.glass.blockID);
                    world.setBlock(baseX + 14, y, baseZ + 18, Block.glass.blockID);
                    world.setBlock(baseX + 16, y, baseZ + 18, Block.glass.blockID);
                    world.setBlock(baseX + 15, y, baseZ + 19, Block.blockGold.blockID);
                }
                // Ice can melt at different ticks and push the camera. Contain the transparent layer.
                for (int y = 150; y <= 151; y++)
                    world.setBlock(baseX + 15, y, baseZ + 18, Block.waterStill.blockID);
                for (int x = 17; x <= 19; x++) for (int z = 17; z <= 19; z++) {
                    if (x != 18 || z != 18) world.setBlock(baseX + x, 150, baseZ + z, Block.fence.blockID);
                }
                if (STRESS) {
                    world.setBlock(baseX + 15, 150, baseZ + 22, Block.glowStone.blockID);
                    world.setBlock(baseX + 16, 150, baseZ + 22, Block.chest.blockID);
                }
                var pig = new EntityPig(world);
                pig.setLocationAndAngles(baseX + 18.5, 150, baseZ + 18.5, 0, 0);
                world.spawnEntityInWorld(pig);
                player.playerNetServerHandler.setPlayerLocation(baseX + 15.5, 150, baseZ + 15.5, 0, 0);
            }
            case 2 -> {
                if (STRESS) {
                    player.worldObj.setBlockToAir(baseX + 15, 150, baseZ + 22);
                    player.worldObj.setBlockToAir(baseX + 16, 150, baseZ + 22);
                }
                player.playerNetServerHandler.setPlayerLocation(baseX + 16.5, 150, baseZ + 16.5, 0, 15);
            }
            case 3 -> players.transferPlayerToDimension(player, -1);
            case 4 -> players.transferPlayerToDimension(player, 0);
            case 5 -> {
                // Read the original chunks after the integrated server has restarted, before any new writes.
                BlockIdProbe.checkBoundary(player.worldObj, "server re-entry");
                player.playerNetServerHandler.setPlayerLocation(baseX + 15.5, 150, baseZ + 15.5, 0, 0);
            }
            default -> throw new AssertionError("Unknown step " + step);
        }
        System.out.println("Server step " + step + " dimension " + player.dimension);
        completed = step;
    }
}
