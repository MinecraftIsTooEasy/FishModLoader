package org.moddedmite.fishloader.mapping;

import net.xiaoyu233.fml.mapping.RuntimeNamespace;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.junit.jupiter.api.Assertions.*;

class MappedGameTest {
    @TempDir Path home;

    @Test
    void namedJarBypassesRemapping() throws IOException {
        Path source = namedGame(false, Integer.getInteger("fish.gameRelease", 196));
        var game = MappedGame.prepare(source, home, RuntimeNamespace.NAMED);
        assertEquals(source, game.jar());
        assertFalse(game.cacheHit());
        assertFalse(Files.exists(home.resolve(MappedGame.CACHE_DIR)));
    }

    @Test
    void rejectsMixedNamespacesAndUnsupportedReleases() throws IOException {
        Path mixed = namedGame(true, Integer.getInteger("fish.gameRelease", 196));
        assertThrows(IOException.class, () -> MappedGame.prepare(mixed, home, RuntimeNamespace.NAMED));
        Path unsupported = namedGame(false, 1);
        assertThrows(IOException.class, () -> MappedGame.prepare(unsupported, home, RuntimeNamespace.NAMED));
    }

    private Path namedGame(boolean mixed, int release) throws IOException {
        var source = Files.createTempFile(home, "game", ".jar");
        var client = new ClassWriter(0);
        String name = "net/minecraft/client/MinecraftClient";
        client.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC, name, null, "java/lang/Object", null);
        client.visitField(Opcodes.ACC_STATIC | Opcodes.ACC_FINAL, "MITE_release_number", "I", null, release).visitEnd();
        client.visitEnd();
        try (var jar = new JarOutputStream(Files.newOutputStream(source))) {
            jar.putNextEntry(new JarEntry(name + ".class"));
            jar.write(client.toByteArray());
            jar.putNextEntry(new JarEntry("net/minecraft/server/MinecraftServer.class"));
            if (mixed) {
                jar.putNextEntry(new JarEntry("atv.class"));
                jar.write(client.toByteArray());
            }
        }
        return source;
    }
}
