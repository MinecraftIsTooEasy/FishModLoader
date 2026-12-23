package org.moddedmite.fishloader;

import net.xiaoyu233.fml.mapping.CachedMappedJar;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.moddedmite.fishloader.testing.JarBuilder;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.List;
import java.util.jar.JarFile;

import static org.assertj.core.api.Assertions.assertThat;

class StorageCacheTest {
    private static final String CLASS_PATH = StorageCacheTest.class.getName().replace('.', '/');

    @Test
    void checkCache(@TempDir Path dir) throws IOException {
        try (var resource = CachedMappedJar.class.getResourceAsStream("remap-tools.txt")) {
            assertThat(resource).as("remap tool versions").isNotNull();
            String tools = new String(resource.readAllBytes(), StandardCharsets.UTF_8);
            for (String module : List.of("net.fabricmc:tiny-remapper:", "net.fabricmc:mapping-io:", "org.ow2.asm:asm:")) {
                if (tools.lines().noneMatch(line -> line.startsWith(module) && line.length() > module.length())) {
                    throw new AssertionError("Missing tool version for " + module);
                }
            }
        }
        Path source = dir.resolve("example.jar");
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
        return CachedMappedJar.fromTiny(source, input, source.getParent()).ensureJarMapped();
    }

    private static Path map(Path source, String name) throws IOException {
        return new CachedMappedJar(source, out -> out.acceptClass(CLASS_PATH, name),
                source.getParent().toFile()).ensureJarMapped();
    }

    private static void writeSource(Path source, int version) throws IOException {
        try (var in = StorageCacheTest.class.getResourceAsStream("StorageCacheTest.class")) {
            new JarBuilder().entry(CLASS_PATH + ".class", in.readAllBytes())
                    .entry("version", new byte[]{(byte) version}).write(source);
        }
    }
}
