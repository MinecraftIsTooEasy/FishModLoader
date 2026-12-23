package org.moddedmite.fishloader.testing;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

/** Small archives for discovery, nested mods and synthetic game classes. */
public final class JarBuilder {
    private final Map<String, byte[]> entries = new LinkedHashMap<>();

    public JarBuilder entry(String path, byte[] content) {
        if (entries.putIfAbsent(path, content) != null) {
            throw new IllegalArgumentException("Duplicate jar entry " + path);
        }
        return this;
    }

    public Path write(Path path) throws IOException {
        return Files.write(path, bytes());
    }

    public byte[] bytes() throws IOException {
        var out = new ByteArrayOutputStream();
        try (var jar = new JarOutputStream(out)) {
            for (var entry : entries.entrySet()) {
                var file = new JarEntry(entry.getKey());
                file.setTimeLocal(java.time.LocalDateTime.of(2000, 1, 1, 0, 0));
                jar.putNextEntry(file);
                jar.write(entry.getValue());
                jar.closeEntry();
            }
        }
        return out.toByteArray();
    }
}
