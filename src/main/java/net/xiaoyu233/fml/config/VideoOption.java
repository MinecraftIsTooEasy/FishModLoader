package net.xiaoyu233.fml.config;

import com.google.gson.JsonPrimitive;
import net.xiaoyu233.fml.FishLoader;
import net.xiaoyu233.fml.util.Constants;

import java.io.IOException;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.Set;

import static net.xiaoyu233.fml.config.LoaderConfig.VIDEO;

/** R196 client settings read before the transformer and LWJGL select their backends. */
public enum VideoOption {
    VULKAN("preferVulkan", "fish.renderer", true),
    BATCH("terrainBatch", "fish.vulkan.terrainBatch", false),
    BUDGET("terrainBudget", "fish.vulkan.terrainBudget", false),
    METAL("macPresenter", "fish.vulkan.macPresenter", false);

    private final ConfigValue<Boolean> setting;
    private final String property;
    private final String override;

    VideoOption(String key, String property, boolean defaultValue) {
        setting = VIDEO.define(key, defaultValue, ValueCodec.BOOLEAN).requiresRestart();
        this.property = property;
        // The launch-only offscreen comparison and the Metal overlay share one presentation path.
        boolean copy = property.equals("fish.vulkan.macPresenter") && Boolean.getBoolean("fish.vulkan.offscreen")
                && System.getProperty(property) == null;
        override = copy ? "false" : System.getProperty(property);
    }

    public static void initialize() {
        migrateFrameLimit();
        // No second editor for settings owned by the video screen.
        VIDEO.reload();
        for (VideoOption option : values()) {
            if (!option.locked() && option.setting.get()) {
                // The menu must always leave a path back to OpenGL on an unsupported device.
                System.setProperty(option.property, option == VULKAN ? "auto" : "true");
            }
        }
    }

    private static void migrateFrameLimit() {
        var path = LoaderConfig.INSTANCE.path();
        try {
            var loader = ConfigFile.read(path);
            if (loader.has("config_version") && ValueCodec.INT.decode(loader.get("config_version")) > Constants.FML_CONFIG_VERSION) return;
            if (!loader.has("Client") || !loader.get("Client").isJsonObject()) return;
            var client = loader.getAsJsonObject("Client");
            var old = client.get("fpsLimit");
            if (old == null) return;
            var video = ConfigFile.read(VIDEO.path());
            if (video.has("config_version") && ValueCodec.INT.decode(video.get("config_version")) > 1) return;
            // Validate and commit the destination before retiring the old key.
            if (!video.has("fpsLimit")) {
                var value = old.isJsonObject() ? old.getAsJsonObject().get("value") : old;
                VIDEO.save(LoaderConfig.FPS_LIMIT, ValueCodec.INT.decode(value));
            } else if (!VIDEO.reload().successful()) return;
            client.remove("fpsLimit");
            if (client.isEmpty() || client.size() == 1 && client.has("_comment")) loader.remove("Client");
            ConfigFile.write(path, loader);
        } catch (IOException | RuntimeException e) {
            FishLoader.LOGGER.warn("Keeping previous frame limit configuration", e);
        }
    }

    public boolean locked() { return override != null; }

    public static boolean forcedVulkan() {
        return VULKAN.locked() && VULKAN.override.strip().equalsIgnoreCase("vulkan");
    }

    public boolean requested() {
        if (!locked()) return setting.get();
        return this == VULKAN ? !override.strip().equalsIgnoreCase("opengl") : Boolean.parseBoolean(override);
    }

    public static EnumSet<VideoOption> saved() {
        return selection(false);
    }

    public static EnumSet<VideoOption> defaults() {
        return selection(true);
    }

    private static EnumSet<VideoOption> selection(boolean defaults) {
        var result = EnumSet.noneOf(VideoOption.class);
        for (VideoOption option : values()) {
            boolean enabled = defaults ? option.setting.defaultValue() : option.setting.savedValue();
            if (option.locked() ? option.requested() : enabled) result.add(option);
        }
        return result;
    }

    public static void save(Set<VideoOption> enabled, int cap) throws IOException {
        var edits = new LinkedHashMap<ConfigEntry<?>, com.google.gson.JsonElement>();
        for (VideoOption option : values()) {
            if (!option.locked() && enabled.contains(option) != option.setting.savedValue())
                edits.put(option.setting.entry, new JsonPrimitive(enabled.contains(option)));
        }
        if (cap != LoaderConfig.FPS_LIMIT.get()) edits.put(LoaderConfig.FPS_LIMIT.entry, new JsonPrimitive(cap));
        if (!edits.isEmpty()) VIDEO.registry().saveEdits(edits);
    }
}
