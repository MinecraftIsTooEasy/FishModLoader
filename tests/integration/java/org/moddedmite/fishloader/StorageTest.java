package org.moddedmite.fishloader;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.xiaoyu233.fml.FishLoader;
import net.xiaoyu233.fml.config.ConfigCategory;
import net.xiaoyu233.fml.config.ConfigEntry;
import net.xiaoyu233.fml.config.ConfigRegistry;
import net.xiaoyu233.fml.config.ConfigRoot;
import net.xiaoyu233.fml.config.Configs;
import net.xiaoyu233.fml.config.LoaderConfig;
import net.xiaoyu233.fml.config.ModConfig;
import net.xiaoyu233.fml.config.ValueCodec;
import net.xiaoyu233.fml.util.FieldReference;
import org.apache.commons.lang3.Range;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StorageTest {
    @Test
    void checkConfig() throws IOException {
        var number = new FieldReference<>(1);
        var limit = new FieldReference<>(3);
        var root = ConfigRoot.create(2).addEntry(ConfigCategory.of("group")
                .addEntry(ConfigEntry.of("number", number).withComment("数字"))
                .addEntry(ConfigEntry.ranged("limit", limit, Range.of(0, 10))));
        var registry = new ConfigRegistry(root, new File("storage.json"));
        Path file = registry.getPathToConfigFile().toPath();
        Files.createDirectories(file.getParent());
        Files.writeString(file, """
                {"config_version":1, "group":{"number":{"value":7}, "limit":15, "unknown":"保留"}}
                """);
        registry.reloadConfig();
        assertThat(number.get()).isEqualTo(7);
        assertThat(limit.get()).isEqualTo(10);
        JsonObject updated = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
        assertThat(updated.get("config_version").getAsInt()).isEqualTo(2);
        assertThat(root.read(updated).isDirty()).isFalse();

        number.set(8);
        registry.saveConfig();
        registry.reloadConfig();
        JsonObject group = JsonParser.parseString(Files.readString(file)).getAsJsonObject().getAsJsonObject("group");
        assertThat(number.get()).isEqualTo(8);
        assertThat(group.get("unknown").getAsString()).isEqualTo("保留");
        assertThat(group.getAsJsonObject("number").get("_comment").getAsString()).isEqualTo("数字");

        var callbacks = new AtomicInteger();
        registry.setReloadRun(callbacks::incrementAndGet);
        Files.writeString(file, """
                {"group":{"number":17,"limit":1.5}}
                """);
        registry.reloadConfig();
        assertThat(number.get()).isEqualTo(8);
        assertThat(limit.get()).isEqualTo(10);
        assertThat(callbacks).hasValue(0);
        checkProtectedConfig(file, registry, "[1]");
        checkProtectedConfig(file, registry, "{\"config_version\":3}");
    }

    private enum Mode { NORMAL, STRICT }

    @Test
    void checkModConfig() throws IOException {
        var callbacks = new AtomicInteger();
        var config = ModConfig.create("test/settings.json", 1).onReload(callbacks::incrementAndGet);
        var count = config.define("server.count", 3L, ValueCodec.LONG);
        var enabled = config.define("server.enabled", true, ValueCodec.BOOLEAN).comment("Enabled");
        var mode = config.define("mode", Mode.NORMAL, ValueCodec.ofEnum(Mode.class)).requiresRestart();
        var list = config.define("names", List.of("one"), ValueCodec.STRINGS);
        var range = config.define("range", 1, ValueCodec.intRange(0, 10));
        var custom = config.define("custom", 1, new ValueCodec<Integer>(
                json -> json.getAsJsonObject().get("n").getAsInt(),
                n -> { var object = new JsonObject(); object.addProperty("n", n); return object; }));
        Path path = config.path();
        Files.createDirectories(path.getParent());
        Files.writeString(path, "{");
        assertThat(config.register().successful()).isFalse();
        assertThat(count.get()).isEqualTo(3L);
        assertThat(callbacks).hasValue(0);
        assertThat(Files.readString(path)).isEqualTo("{");
        Files.writeString(path, """
                {"server":{"count":9007199254740993,"enabled":false},"other":42}
                """);
        assertThat(config.reload().rewritten()).isTrue();
        assertThat(count.get()).isEqualTo(9007199254740993L);
        assertThat(enabled.get()).isFalse();
        assertThat(callbacks).hasValue(1);
        assertThat(config.reload().rewritten()).isFalse();
        String broken = """
                {"server":{"count":99,"enabled":"false"}}
                """;
        Files.writeString(path, broken);
        var failure = config.reload();
        assertThat(failure.successful()).isFalse();
        assertThat(failure.error()).hasMessageContaining("server.enabled");
        assertThat(count.get()).isEqualTo(9007199254740993L);
        assertThat(callbacks).hasValue(2);
        assertThatThrownBy(() -> config.save(count, 40L)).isInstanceOf(IllegalArgumentException.class);
        assertThat(Files.readString(path)).isEqualTo(broken);
        assertThat(count.get()).isEqualTo(9007199254740993L);
        Files.writeString(path, "{\"other\":42}");
        config.reload();
        config.save(range, 55);
        assertThat(range.get()).isEqualTo(10);
        config.save(count, 9007199254740992L);
        assertThat(config.save(count, 9007199254740993L).rewritten()).isTrue();
        assertThat(config.reload().successful()).isTrue();
        assertThat(count.get()).isEqualTo(9007199254740993L);
        config.save(custom, 7);
        config.save(list, List.of("two", "three"));
        assertThat(config.save(mode, Mode.STRICT).restartRequired()).isTrue();
        assertThat(mode.get()).isEqualTo(Mode.NORMAL);
        assertThat(mode.savedValue()).isEqualTo(Mode.STRICT);
        assertThat(config.reload().restartRequired()).isTrue();
        assertThat(custom.get()).isEqualTo(7);
        assertThat(list.get()).containsExactly("two", "three");
        assertThat(Files.readString(path)).contains("\"other\": 42");
        var nextLaunch = ModConfig.create("test/settings.json", 1);
        var nextMode = nextLaunch.define("mode", Mode.NORMAL, ValueCodec.ofEnum(Mode.class)).requiresRestart();
        assertThat(nextLaunch.reload().successful()).isTrue();
        assertThat(nextMode.get()).isEqualTo(Mode.STRICT);
        assertThatThrownBy(nextLaunch::register)
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("settings.json");
        Configs.Client.FPS_LIMIT.set(92);
        assertThat(LoaderConfig.FPS_LIMIT.get()).isEqualTo(92);
        assertThat(Configs.CONFIG).isSameAs(FishLoader.CONFIG_REGISTRY.getRoot());
        assertThatThrownBy(() -> FishLoader.getAllConfigRegistries().clear())
                .isInstanceOf(UnsupportedOperationException.class);
    }

    private static void checkProtectedConfig(Path file, ConfigRegistry registry, String original) throws IOException {
        Files.writeString(file, original);
        if (original.startsWith("{")) registry.reloadConfig();
        assertThatThrownBy(registry::saveConfig).isInstanceOf(IOException.class);
        assertThat(Files.readString(file)).isEqualTo(original);
    }
}
