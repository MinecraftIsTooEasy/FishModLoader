package net.xiaoyu233.fml.config;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.xiaoyu233.fml.util.FileSystemUtil;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

final class ConfigFile {
    private ConfigFile() {}

    static JsonObject read(Path file) throws IOException {
        if (Files.notExists(file)) return new JsonObject();
        try (var reader = Files.newBufferedReader(file)) {
            JsonElement parsed = JsonParser.parseReader(reader);
            if (!parsed.isJsonObject()) throw new IOException("Expected a JSON object in " + file);
            return parsed.getAsJsonObject();
        }
    }

    static void save(Path file, JsonObject settings) throws IOException {
        JsonObject existing = read(file);
        JsonElement version = existing.get(ConfigRoot.CONFIG_VERSION_NAME);
        if (version != null && version.getAsInt() > settings.get(ConfigRoot.CONFIG_VERSION_NAME).getAsInt()) {
            throw new IOException("Cannot overwrite a newer configuration in " + file);
        }
        merge(existing, settings);
        write(file, existing);
    }

    private static void merge(JsonObject existing, JsonObject settings) {
        for (var entry : settings.entrySet()) {
            String key = entry.getKey();
            JsonElement old = existing.get(key);
            JsonElement value = entry.getValue();
            if (old != null && old.isJsonObject() && value.isJsonObject()) {
                merge(old.getAsJsonObject(), value.getAsJsonObject());
            } else {
                existing.add(key, value);
            }
        }
    }

    static void write(Path file, JsonElement json) throws IOException {
        // Replace the target of a linked config without replacing the link itself.
        if (Files.isSymbolicLink(file)) file = file.toRealPath();
        Files.createDirectories(file.getParent());
        Path temp = Files.createTempFile(file.getParent(), ".config-", ".tmp");
        try {
            try (var writer = Files.newBufferedWriter(temp)) {
                Config.GSON.toJson(json, writer);
            }
            FileSystemUtil.replaceFile(temp, file);
        } finally {
            Files.deleteIfExists(temp);
        }
    }
}
