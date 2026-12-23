package worldprobe;

import net.minecraft.*;
import net.minecraft.server.MinecraftServer;

/** Only loaded by the isolated test mod. Mutate the world exclusively on the server thread. */
public final class Scenario {
    public static volatile boolean movePlayer;
    private static int travelTicks;
    private static double originX, originZ;

    public static void tick(MinecraftServer server) {
        // Keep random mob attacks from interrupting a long benchmark on its disposable copy.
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
    }
}
