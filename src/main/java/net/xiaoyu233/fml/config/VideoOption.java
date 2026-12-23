package net.xiaoyu233.fml.config;

import com.google.gson.JsonPrimitive;

import java.io.IOException;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.Set;

/** R196 client settings read before the transformer and LWJGL select their backends. */
public enum VideoOption {
    VULKAN("preferVulkan", "fish.renderer"),
    BATCH("terrainBatch", "fish.vulkan.terrainBatch"),
    BUDGET("terrainBudget", "fish.vulkan.terrainBudget"),
    METAL("macPresenter", "fish.vulkan.macPresenter");

    private static final class Schema {
        static final ModConfig CONFIG = ModConfig.create("fish-video.json", 1);
    }

    private final ConfigValue<Boolean> setting;
    private final String property;
    private final String override;
    public final String overrideKey;

    VideoOption(String key, String property) {
        setting = Schema.CONFIG.define(key, false, ValueCodec.BOOLEAN).requiresRestart();
        this.property = property;
        // The launch-only offscreen comparison and the Metal overlay share one presentation path.
        boolean copy = property.equals("fish.vulkan.macPresenter") && Boolean.getBoolean("fish.vulkan.offscreen")
                && System.getProperty(property) == null;
        overrideKey = copy ? "fish.vulkan.offscreen" : property;
        override = copy ? "false" : System.getProperty(property);
    }

    public static void initialize() {
        Schema.CONFIG.register();
        for (VideoOption option : values()) {
            if (!option.locked() && option.setting.get()) {
                // The menu must always leave a path back to OpenGL on an unsupported device.
                System.setProperty(option.property, option == VULKAN ? "auto" : "true");
            }
        }
    }

    public boolean locked() { return override != null; }

    public boolean requested() {
        if (!locked()) return setting.get();
        return this == VULKAN ? !override.strip().equalsIgnoreCase("opengl") : Boolean.parseBoolean(override);
    }

    public static EnumSet<VideoOption> saved() {
        var result = EnumSet.noneOf(VideoOption.class);
        for (VideoOption option : values()) {
            if (option.locked() ? option.requested() : option.setting.savedValue()) result.add(option);
        }
        return result;
    }

    public static void save(Set<VideoOption> enabled) throws IOException {
        var edits = new LinkedHashMap<ConfigEntry<?>, com.google.gson.JsonElement>();
        for (VideoOption option : values()) {
            if (!option.locked() && enabled.contains(option) != option.setting.savedValue())
                edits.put(option.setting.entry, new JsonPrimitive(enabled.contains(option)));
        }
        if (!edits.isEmpty()) Schema.CONFIG.registry().saveEdits(edits);
    }
}
