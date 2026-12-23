package net.xiaoyu233.fml.config;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.Strictness;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import org.moddedmite.fishloader.config.FileReplacement;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

final class ConfigFile {
    private ConfigFile() {}

    static JsonObject read(Path file) throws IOException {
        if (Files.notExists(file)) return new JsonObject();
        try (var reader = new JsonReader(Files.newBufferedReader(file))) {
            reader.setStrictness(Strictness.STRICT);
            JsonElement parsed = JsonParser.parseReader(reader);
            if (!parsed.isJsonObject() || reader.peek() != JsonToken.END_DOCUMENT) throw new IOException("Expected a JSON object in " + file);
            return parsed.getAsJsonObject();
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
            FileReplacement.replace(temp, file);
        } finally {
            Files.deleteIfExists(temp);
        }
    }
}
