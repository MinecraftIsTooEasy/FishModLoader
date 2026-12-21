package net.xiaoyu233.fml.relaunch;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.api.DedicatedServerModInitializer;
import net.fabricmc.api.ModInitializer;
import net.xiaoyu233.fml.FishLoader;

/** Called at the game-specific injection points, after preLaunch and before registry finalization. */
public final class ModEntrypoints {
    private ModEntrypoints() {}

    public static void initializeClient() {
        initializeCommon();
        FishLoader.invokeEntrypoints("client", ClientModInitializer.class, ClientModInitializer::onInitializeClient);
    }

    public static void initializeServer() {
        initializeCommon();
        FishLoader.invokeEntrypoints("server", DedicatedServerModInitializer.class, DedicatedServerModInitializer::onInitializeServer);
    }

    private static void initializeCommon() {
        FishLoader.invokeEntrypoints("main", ModInitializer.class, mod -> {
            mod.createConfig().ifPresent(config -> {
                FishLoader.addConfigRegistry(config);
                config.reloadConfig();
            });
            mod.onInitialize();
        });
    }
}
