package org.moddedmite.fishloader;

import com.google.gson.JsonParser;
import net.xiaoyu233.fml.FishLoader;
import net.xiaoyu233.fml.config.LoaderConfig;
import net.xiaoyu233.fml.config.VideoOption;
import org.junit.jupiter.api.Test;
import org.junitpioneer.jupiter.RestoreSystemProperties;
import org.junitpioneer.jupiter.SetSystemProperty;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StorageVideoTest {
    @Test
    @RestoreSystemProperties
    @SetSystemProperty(key = "fish.vulkan.terrainBatch", value = "false")
    @SetSystemProperty(key = "fish.vulkan.offscreen", value = "true")
    void checkVideoOptions() throws IOException {
        var file = Path.of("config/fish-video.json");
        Files.createDirectories(file.getParent());
        Files.writeString(file, """
                {"preferVulkan":true, "terrainBatch":true, "macPresenter":true, "unknown":42}
                """);
        var legacy = LoaderConfig.INSTANCE.path();
        Files.writeString(legacy, """
                {"Client":{"fpsLimit":{"value":137},"keep":true},"other":7}
                """);
        VideoOption.initialize();
        LoaderConfig.INSTANCE.register();
        var migrated = JsonParser.parseString(Files.readString(legacy)).getAsJsonObject();
        var client = migrated.getAsJsonObject("Client");
        assertThat(client.has("fpsLimit")).isFalse();
        assertThat(client.get("keep").getAsBoolean()).isTrue();
        assertThat(migrated.get("other").getAsInt()).isEqualTo(7);
        assertThat(LoaderConfig.FPS_LIMIT.get()).isEqualTo(137);
        assertThat(FishLoader.getAllConfigRegistries())
                .noneMatch(reg -> reg.getPathToConfigFile().toPath().equals(file));
        assertThat(System.getProperty("fish.renderer")).isEqualTo("auto");
        assertThat(VideoOption.BATCH.locked()).isTrue();
        assertThat(VideoOption.METAL.locked()).isTrue();
        assertThat(Boolean.getBoolean("fish.vulkan.macPresenter")).isFalse();
        assertThat(VideoOption.saved()).containsExactly(VideoOption.VULKAN);
        VideoOption.save(java.util.Set.of(VideoOption.BUDGET), 165);
        var json = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
        assertThat(json.get("fpsLimit").getAsInt()).isEqualTo(165);
        assertThat(LoaderConfig.FPS_LIMIT.get()).isEqualTo(165);
        assertThat(json.get("unknown").getAsInt()).isEqualTo(42);
        assertThat(json.get("terrainBatch").getAsBoolean()).isTrue();
        assertThat(VideoOption.saved()).containsExactly(VideoOption.BUDGET);
        assertThat(VideoOption.VULKAN.requested()).isTrue();
        assertThat(VideoOption.BUDGET.requested()).isFalse();
        checkVideoWriteFailure(file);
        checkFrameLimitMigration(legacy, file);
    }

    private static void checkFrameLimitMigration(Path legacy, Path video) throws IOException {
        String old = "{\"Client\":{\"fpsLimit\":90}}";
        Files.writeString(legacy, old);
        for (String protectedVideo : List.of("{", "{\"fpsLimit\":\"invalid\"}",
                "{\"config_version\":2,\"fpsLimit\":175}", "{\"terrainBudget\":123}")) {
            Files.writeString(video, protectedVideo);
            VideoOption.initialize();
            if (!Files.readString(legacy).equals(old) || !Files.readString(video).equals(protectedVideo)) {
                throw new AssertionError("Migration changed a protected configuration: " + protectedVideo);
            }
        }
        Files.writeString(video, "{\"fpsLimit\":144,\"extra\":42}");
        VideoOption.initialize();
        if (LoaderConfig.FPS_LIMIT.get() != 144 || Files.readString(legacy).contains("fpsLimit")
                || !Files.readString(video).contains("extra")) {
            throw new AssertionError("Existing video configuration must win");
        }
        String newer = "{\"config_version\":2,\"Client\":{\"fpsLimit\":90}}";
        Files.writeString(legacy, newer);
        VideoOption.initialize();
        if (!Files.readString(legacy).equals(newer)) throw new AssertionError("Changed newer loader configuration");
    }

    private static void checkVideoWriteFailure(Path file) throws IOException {
        Files.writeString(file, "{");
        assertThatThrownBy(() -> VideoOption.save(java.util.Set.of(), 90))
                .isInstanceOfAny(IOException.class, IllegalArgumentException.class, com.google.gson.JsonParseException.class);
        assertThat(LoaderConfig.FPS_LIMIT.get()).isEqualTo(165);
        assertThat(Files.readString(file)).isEqualTo("{");
        assertThat(VideoOption.saved()).contains(VideoOption.BUDGET);
    }
}
