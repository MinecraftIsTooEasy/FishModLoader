package net.xiaoyu233.fml.config;

import com.google.gson.JsonElement;
import net.xiaoyu233.fml.util.FieldReference;
import org.moddedmite.fishloader.config.ConfigRegistries;

import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/** Define settings once, then return this object from ModInitializer.createModConfig(). */
public final class ModConfig {
    private final ConfigRegistry registry;
    public static final Path DIRECTORY = Path.of("config");
    private final Map<String, ConfigCategory> groups = new HashMap<>();

    private ModConfig(Path path, int version) {
        if (path.isAbsolute() || path.normalize().startsWith("..") || path.normalize().toString().isBlank()) {
            throw new IllegalArgumentException("Expected a file relative to config/: " + path);
        }
        registry = new ConfigRegistry(ConfigRoot.create(version), path.normalize().toFile());
        groups.put("", registry.getRoot());
    }

    public static ModConfig create(String file, int version) {
        return new ModConfig(Path.of(file), version);
    }

    public Path path() { return registry.getPathToConfigFile().toPath(); }

    @SuppressWarnings("unchecked")
    public <T> ConfigValue<T> define(String key, T initial, ValueCodec<T> codec) {
        T value = codec.decode(codec.encode(Objects.requireNonNull(initial)));
        int separator = key.lastIndexOf('.');
        String parent = separator < 0 ? "" : key.substring(0, separator);
        String name = key.substring(separator + 1);
        checkKey(key);
        ConfigCategory group = category(parent);
        ensureAvailable(group, name);
        Codec<T> bridge = Codec.adapt((Class<T>) value.getClass(), codec);
        var entry = new ConfigEntry<>(name, bridge, value, new FieldReference<>(value));
        group.addEntry(entry);
        return new ConfigValue<>(this, entry);
    }

    private static void checkKey(String key) {
        for (String name : key.split("\\.", -1)) {
            if (name.isBlank() || name.equals("_comment") || name.equals(ConfigRoot.CONFIG_VERSION_NAME)) {
                throw new IllegalArgumentException("Invalid configuration key " + key);
            }
        }
    }

    private static void ensureAvailable(ConfigCategory group, String key) {
        if (group.getChild().stream().anyMatch(c -> c.getName().equals(key))) {
            throw new IllegalArgumentException("Duplicate configuration key " + key + " in " + group.getName());
        }
    }

    ConfigCategory category(String path) {
        ConfigCategory group = groups.get(path);
        if (group != null) return group;
        int separator = path.lastIndexOf('.');
        ConfigCategory parent = category(separator < 0 ? "" : path.substring(0, separator));
        String name = path.substring(separator + 1);
        ensureAvailable(parent, name);
        group = ConfigCategory.of(name);
        parent.addEntry(group);
        groups.put(path, group);
        return group;
    }

    public ModConfig onReload(Runnable callback) {
        registry.setReloadRun(Objects.requireNonNull(callback));
        return this;
    }

    /** Register once for the editor and /configs reload, then load immediately. */
    public ConfigLoadResult register() {
        ConfigRegistries.add(registry);
        return reload();
    }

    public ConfigLoadResult reload() { return registry.load(); }

    /** Validate and persist an edit before publishing it to readers. */
    public <T> ConfigLoadResult save(ConfigValue<T> key, T value) throws IOException {
        if (key.owner != this) throw new IllegalArgumentException("Setting is not part of " + path());
        JsonElement encoded = key.entry.getCodec().write(Objects.requireNonNull(value));
        return registry.saveEdits(Map.of(key.entry, encoded));
    }

    ConfigRegistry registry() { return registry; }
}
