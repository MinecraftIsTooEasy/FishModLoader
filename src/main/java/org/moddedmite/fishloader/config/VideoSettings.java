package org.moddedmite.fishloader.config;

import net.xiaoyu233.fml.config.ConfigValue;
import net.xiaoyu233.fml.config.ModConfig;
import net.xiaoyu233.fml.config.ValueCodec;

/** Shared by the client bootstrap and optional modules. Defining the handles performs no file I/O. */
public final class VideoSettings {
    public static final int VERSION = 1;
    public static final ModConfig VIDEO = ModConfig.create("fish-video.json", VERSION);
    public static final ConfigValue<Integer> FPS_LIMIT = VIDEO.define("fpsLimit", 120, ValueCodec.INT);
    public static final ConfigValue<Boolean> VULKAN = option("preferVulkan", true);
    public static final ConfigValue<Boolean> BATCH = option("terrainBatch", false);
    public static final ConfigValue<Boolean> BUDGET = option("terrainBudget", false);
    public static final ConfigValue<Boolean> METAL = option("macPresenter", false);

    private VideoSettings() {}

    private static ConfigValue<Boolean> option(String key, boolean initial) {
        return VIDEO.define(key, initial, ValueCodec.BOOLEAN).requiresRestart();
    }
}
