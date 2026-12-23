package org.moddedmite.fishloader.mapping;

import net.xiaoyu233.fml.mapping.CachedMappedJar;
import net.xiaoyu233.fml.mapping.RuntimeNamespace;
import net.xiaoyu233.fml.util.MITEReleaseReader;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Set;
import java.util.jar.JarFile;

/** The game code source to install in Knot and the outcome of the local remap cache lookup. */
public record MappedGame(Path jar, boolean cacheHit) {
    public static final String CACHE_DIR = ".fish";

    public static MappedGame prepare(Path source, Path home, RuntimeNamespace namespace) throws IOException {
        if (namespace == RuntimeNamespace.NAMED) {
            String release = MITEReleaseReader.fromJar(source);
            try (var jar = new JarFile(source.toFile())) {
                if (jar.getJarEntry("net/minecraft/client/MinecraftClient.class") == null
                        || jar.getJarEntry("net/minecraft/server/MinecraftServer.class") == null
                        || jar.getJarEntry("atv.class") != null || jar.getJarEntry("net/minecraft/Minecraft.class") != null
                        || !Set.of("195", "196").contains(release)
                        || !release.equals(System.getProperty("fish.gameRelease", "196"))) {
                    throw new IOException("Fish Loom requires the named MITE game JAR for the selected release: " + source);
                }
            }
            return new MappedGame(source, false);
        }

        try (var mappings = MappedGame.class.getResourceAsStream("/mappings.tiny")) {
            if (mappings == null) throw new IOException("FishLoader is missing mappings.tiny");
            return CachedMappedJar.fromTiny(source, mappings, home).map();
        }
    }
}
