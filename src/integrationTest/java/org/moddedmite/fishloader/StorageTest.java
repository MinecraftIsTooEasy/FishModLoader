package org.moddedmite.fishloader;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.xiaoyu233.fml.FishLoader;
import net.xiaoyu233.fml.config.Configs;
import net.xiaoyu233.fml.config.LoaderConfig;
import net.xiaoyu233.fml.config.ModConfig;
import net.xiaoyu233.fml.config.ValueCodec;
import net.xiaoyu233.fml.config.VideoOption;
import net.xiaoyu233.fml.config.ConfigCategory;
import net.xiaoyu233.fml.config.ConfigEntry;
import net.xiaoyu233.fml.config.ConfigRegistry;
import net.xiaoyu233.fml.config.ConfigRoot;
import net.xiaoyu233.fml.mapping.CachedMappedJar;
import net.xiaoyu233.fml.util.FieldReference;
import org.apache.commons.lang3.Range;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;

class StorageTest {
    private static final String CLASS_PATH = StorageTest.class.getName().replace('.', '/');

    @Test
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
        System.setProperty("fish.vulkan.terrainBatch", "false");
        System.setProperty("fish.vulkan.offscreen", "true");
        VideoOption.initialize();
        LoaderConfig.INSTANCE.register();
        var migrated = JsonParser.parseString(Files.readString(legacy)).getAsJsonObject();
        var client = migrated.getAsJsonObject("Client");
        if (client.has("fpsLimit") || !client.get("keep").getAsBoolean() || migrated.get("other").getAsInt() != 7
                || LoaderConfig.FPS_LIMIT.get() != 137 || FishLoader.getAllConfigRegistries().stream()
                .anyMatch(reg -> reg.getPathToConfigFile().toPath().equals(file)))
            throw new AssertionError("Video frame limit migration or editor isolation failed");
        if (!"auto".equals(System.getProperty("fish.renderer")) || !VideoOption.BATCH.locked()
                || !VideoOption.METAL.locked() || Boolean.getBoolean("fish.vulkan.macPresenter")
                || !VideoOption.saved().equals(java.util.Set.of(VideoOption.VULKAN)))
            throw new AssertionError("Renderer preference or explicit override lost");
        VideoOption.save(java.util.Set.of(VideoOption.BUDGET), 165);
        var json = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
        if (json.get("fpsLimit").getAsInt() != 165 || LoaderConfig.FPS_LIMIT.get() != 165
                || json.get("unknown").getAsInt() != 42 || !json.get("terrainBatch").getAsBoolean()
                || !VideoOption.saved().equals(java.util.Set.of(VideoOption.BUDGET))
                || !VideoOption.VULKAN.requested() || VideoOption.BUDGET.requested())
            throw new AssertionError("Video edit changed runtime or overwrote an override");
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
        try {
            VideoOption.save(java.util.Set.of(), 90);
            throw new AssertionError("Overwrote a damaged video config");
        } catch (IOException | IllegalArgumentException | com.google.gson.JsonParseException expected) {
            if (LoaderConfig.FPS_LIMIT.get() != 165 || !Files.readString(file).equals("{") || !VideoOption.saved().contains(VideoOption.BUDGET))
                throw new AssertionError("Failed edit was published", expected);
        }
    }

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
        if (number.get() != 7 || limit.get() != 10) throw new AssertionError("Invalid migration or clamping");
        JsonObject updated = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
        if (updated.get("config_version").getAsInt() != 2 || root.read(updated).isDirty()) {
            throw new AssertionError("Config was not normalized in one pass");
        }

        number.set(8);
        registry.saveConfig();
        registry.reloadConfig();
        JsonObject group = JsonParser.parseString(Files.readString(file)).getAsJsonObject().getAsJsonObject("group");
        if (number.get() != 8 || !"保留".equals(group.get("unknown").getAsString())
                || !"数字".equals(group.getAsJsonObject("number").get("_comment").getAsString())) {
            throw new AssertionError("Lost configuration data during save");
        }

        var callbacks = new AtomicInteger();
        registry.setReloadRun(callbacks::incrementAndGet);
        Files.writeString(file, """
                {"group":{"number":17,"limit":1.5}}
                """);
        registry.reloadConfig();
        if (number.get() != 8 || limit.get() != 10 || callbacks.get() != 0) throw new AssertionError("Partial legacy reload");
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
        if (config.register().successful() || count.get() != 3 || callbacks.get() != 0
                || !Files.readString(path).equals("{")) throw new AssertionError("First load defaults");
        Files.writeString(path, """
                {"server":{"count":9007199254740993,"enabled":false},"other":42}
                """);
        if (!config.reload().rewritten() || count.get() != 9007199254740993L || enabled.get()
                || callbacks.get() != 1 || config.reload().rewritten()) throw new AssertionError("Config migration");
        String broken = """
                {"server":{"count":99,"enabled":"false"}}
                """;
        Files.writeString(path, broken);
        var failure = config.reload();
        if (failure.successful() || !failure.error().getMessage().contains("server.enabled")
                || count.get() != 9007199254740993L || callbacks.get() != 2) throw new AssertionError("Partial reload");
        try {
            config.save(count, 40L);
            throw new AssertionError("Saved over invalid settings");
        } catch (IllegalArgumentException expected) {
            if (!Files.readString(path).equals(broken) || count.get() != 9007199254740993L) throw expected;
        }
        Files.writeString(path, "{\"other\":42}");
        config.reload();
        config.save(range, 55);
        if (range.get() != 10) throw new AssertionError("Range not enforced");
        config.save(count, 9007199254740992L);
        if (!config.save(count, 9007199254740993L).rewritten() || !config.reload().successful()
                || count.get() != 9007199254740993L) throw new AssertionError("Long precision lost");
        config.save(custom, 7);
        config.save(list, List.of("two", "three"));
        if (!config.save(mode, Mode.STRICT).restartRequired() || mode.get() != Mode.NORMAL
                || mode.savedValue() != Mode.STRICT || !config.reload().restartRequired()
                || custom.get() != 7 || !list.get().equals(List.of("two", "three"))
                || !Files.readString(path).contains("\"other\": 42")) throw new AssertionError("Saved settings");
        var nextLaunch = ModConfig.create("test/settings.json", 1);
        var nextMode = nextLaunch.define("mode", Mode.NORMAL, ValueCodec.ofEnum(Mode.class)).requiresRestart();
        if (!nextLaunch.reload().successful() || nextMode.get() != Mode.STRICT) throw new AssertionError("Restart lost");
        try {
            nextLaunch.register();
            throw new AssertionError("Duplicate registration accepted");
        } catch (IllegalArgumentException expected) {
            if (!expected.getMessage().contains("settings.json")) throw expected;
        }
        Configs.Client.FPS_LIMIT.set(92);
        if (LoaderConfig.FPS_LIMIT.get() != 92 || Configs.CONFIG != FishLoader.CONFIG_REGISTRY.getRoot()) {
            throw new AssertionError("Legacy settings disconnected");
        }
        try {
            FishLoader.getAllConfigRegistries().clear();
            throw new AssertionError("Mutable registry snapshot");
        } catch (UnsupportedOperationException expected) {
            // Snapshot is read-only.
        }
    }

    private static void checkProtectedConfig(Path file, ConfigRegistry registry, String original) throws IOException {
        Files.writeString(file, original);
        if (original.startsWith("{")) registry.reloadConfig();
        try {
            registry.saveConfig();
            throw new AssertionError("Invalid document was overwritten");
        } catch (IOException expected) {
            if (!Files.readString(file).equals(original)) throw new AssertionError("Invalid document changed");
        }
    }

    @Test
    void checkCache() throws IOException {
        try (var resource = CachedMappedJar.class.getResourceAsStream("remap-tools.txt")) {
            if (resource == null) throw new AssertionError("Missing remap tool versions");
            String tools = new String(resource.readAllBytes(), StandardCharsets.UTF_8);
            for (String module : List.of("net.fabricmc:tiny-remapper:", "net.fabricmc:mapping-io:", "org.ow2.asm:asm:")) {
                if (tools.lines().noneMatch(line -> line.startsWith(module) && line.length() > module.length())) {
                    throw new AssertionError("Missing tool version for " + module);
                }
            }
        }
        Path source = Path.of("example.jar");
        writeSource(source, 1);
        Path tiny = tinyMap(source, "TinyA");
        FileTime fixed = FileTime.fromMillis(900000000000L);
        Files.setLastModifiedTime(tiny, fixed);
        if (!tiny.equals(tinyMap(source, "TinyA")) || !Files.getLastModifiedTime(tiny).equals(fixed)) {
            throw new AssertionError("Warm Tiny mapping rebuilt");
        }
        Path changed = tinyMap(source, "TinyB");
        try (var mapped = new JarFile(changed.toFile())) {
            if (tiny.equals(changed) || mapped.getEntry("TinyB.class") == null) {
                throw new AssertionError("Same-size Tiny mapping change ignored");
            }
        }
        Path first = map(source, "First");
        FileTime sentinel = FileTime.fromMillis(1000000000000L);
        Files.setLastModifiedTime(first, sentinel);
        Files.setLastModifiedTime(source, sentinel);
        if (!map(source, "First").equals(first) || !Files.getLastModifiedTime(first).equals(sentinel)) {
            throw new AssertionError("Unchanged JAR remapped");
        }

        Path second = map(source, "Second");
        if (first.equals(second)) throw new AssertionError("Mapping change ignored");
        writeSource(source, 2);
        Files.setLastModifiedTime(source, sentinel);
        if (tinyMap(source, "TinyB").equals(changed)) throw new AssertionError("Stale Tiny cache");
        Path third = map(source, "Second");
        if (third.equals(second)) throw new AssertionError("Source change ignored");
        Files.writeString(third, "truncated");
        try (JarFile jar = new JarFile(map(source, "Second").toFile())) {
            if (jar.getEntry("Second.class") == null || jar.getInputStream(jar.getEntry("version")).read() != 2) {
                throw new AssertionError("Incorrect cache rebuild");
            }
        }
    }

    private static Path tinyMap(Path source, String name) throws IOException {
        String tiny = "tiny\t2\t0\tofficial\tnamed\nc\t" + CLASS_PATH + "\t" + name + "\n";
        var input = new ByteArrayInputStream(tiny.getBytes(StandardCharsets.UTF_8));
        return CachedMappedJar.fromTiny(source, input, Path.of(".")).ensureJarMapped();
    }

    private static Path map(Path source, String name) throws IOException {
        return new CachedMappedJar(source, out -> out.acceptClass(CLASS_PATH, name),
                new File(".")).ensureJarMapped();
    }

    private static JarEntry entry(String name) {
        var entry = new JarEntry(name);
        entry.setTime(1000000000000L);
        return entry;
    }

    private static void writeSource(Path source, int version) throws IOException {
        try (var out = new JarOutputStream(Files.newOutputStream(source));
             var in = StorageTest.class.getResourceAsStream("StorageTest.class")) {
            out.putNextEntry(entry(CLASS_PATH + ".class"));
            in.transferTo(out);
            out.putNextEntry(entry("version"));
            out.write(version);
        }
    }
}
