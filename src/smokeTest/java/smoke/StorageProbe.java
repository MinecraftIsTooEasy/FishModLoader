package smoke;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.xiaoyu233.fml.config.ConfigCategory;
import net.xiaoyu233.fml.config.ConfigEntry;
import net.xiaoyu233.fml.config.ConfigRegistry;
import net.xiaoyu233.fml.config.ConfigRoot;
import net.xiaoyu233.fml.mapping.CachedMappedJar;
import net.xiaoyu233.fml.util.FieldReference;
import org.apache.commons.lang3.Range;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;

public final class StorageProbe {
    public static void main(String[] args) throws IOException {
        checkConfig();
        checkCache();
        System.out.println("Config and mapped JAR checks passed");
    }

    private static void checkConfig() throws IOException {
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

        checkProtectedConfig(file, registry, "[1]");
        checkProtectedConfig(file, registry, "{\"config_version\":3}");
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

    private static void checkCache() throws IOException {
        Path source = Path.of("example.jar");
        writeSource(source, 1);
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
        Path third = map(source, "Second");
        if (third.equals(second)) throw new AssertionError("Source change ignored");
        Files.writeString(third, "truncated");
        try (JarFile jar = new JarFile(map(source, "Second").toFile())) {
            if (jar.getEntry("Second.class") == null || jar.getInputStream(jar.getEntry("version")).read() != 2) {
                throw new AssertionError("Incorrect cache rebuild");
            }
        }
    }

    private static Path map(Path source, String name) throws IOException {
        return new CachedMappedJar(source, out -> out.acceptClass("smoke/StorageProbe", name),
                new File(".")).ensureJarMapped();
    }

    private static JarEntry entry(String name) {
        var entry = new JarEntry(name);
        entry.setTime(1000000000000L);
        return entry;
    }

    private static void writeSource(Path source, int version) throws IOException {
        try (var out = new JarOutputStream(Files.newOutputStream(source));
             var in = StorageProbe.class.getResourceAsStream("StorageProbe.class")) {
            out.putNextEntry(entry("smoke/StorageProbe.class"));
            in.transferTo(out);
            out.putNextEntry(entry("version"));
            out.write(version);
        }
    }
}
