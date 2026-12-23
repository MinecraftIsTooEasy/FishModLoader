package org.moddedmite.fishloader;

import com.google.gson.Gson;
import org.moddedmite.fishloader.testing.JarBuilder;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static java.nio.charset.StandardCharsets.UTF_8;

/** Uses the distribution's Gson. The caller chooses the descriptor and ZIP entry order. */
public final class ModBuilder {
    private static final Gson GSON = new Gson();
    private final Map<String, Object> metadata = new LinkedHashMap<>();

    private ModBuilder(String id) {
        field("schemaVersion", 1).field("id", id).field("version", "1.0.0");
    }

    public static ModBuilder mod(String id) {
        return new ModBuilder(id);
    }

    public ModBuilder field(String key, Object value) {
        metadata.put(key, value);
        return this;
    }

    public byte[] json() {
        return GSON.toJson(metadata).getBytes(UTF_8);
    }

    public byte[] jar(String descriptor) throws IOException {
        return new JarBuilder().entry(descriptor, json()).bytes();
    }

    public byte[] withChild(String descriptor, byte[] child) throws IOException {
        return withChild(new JarBuilder(), descriptor, child);
    }

    public byte[] withChild(JarBuilder jar, String descriptor, byte[] child) throws IOException {
        field("jars", List.of(Map.of("file", "child.jar")));
        return jar.entry(descriptor, json()).entry("child.jar", child).bytes();
    }
}
