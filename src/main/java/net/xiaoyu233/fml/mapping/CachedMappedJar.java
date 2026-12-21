package net.xiaoyu233.fml.mapping;

import com.google.common.hash.Hashing;
import net.fabricmc.tinyremapper.IMappingProvider;
import net.fabricmc.tinyremapper.NonClassCopyMode;
import net.fabricmc.tinyremapper.OutputConsumerPath;
import net.fabricmc.tinyremapper.TinyRemapper;
import net.xiaoyu233.fml.util.Constants;
import net.xiaoyu233.fml.util.FileSystemUtil;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.jar.JarFile;
import java.util.zip.ZipException;

public class CachedMappedJar {
    private static final Logger LOGGER = LogManager.getLogger("GameRemapper");
    private final Path jarSource;
    private final Path cacheDir;
    private final MappingSnapshot mappings;

    public CachedMappedJar(Path jarSource, IMappingProvider provider, File minecraftDir) throws IOException {
        this.jarSource = jarSource;
        this.mappings = new MappingSnapshot(provider);
        this.cacheDir = minecraftDir.toPath().resolve(".fml").resolve("remappedJars");
        Files.createDirectories(cacheDir);
    }

    public Path ensureJarMapped() {
        try {
            var sourceHash = com.google.common.io.Files.asByteSource(jarSource.toFile()).hash(Hashing.sha256());
            var key = Hashing.sha256().newHasher().putBytes(sourceHash.asBytes())
                    .putUnencodedChars(mappings.fingerprint).hash();
            Path mappedJar = cacheDir.resolve("minecraft-" + Constants.VERSION + "-" + key + ".jar");
            if (isUsable(mappedJar)) {
                LOGGER.info("Found mapped jar cache");
                return mappedJar;
            }

            // TinyRemapper opens its output as a ZIP filesystem. Publish only after it has closed.
            Path staging = Files.createTempDirectory(cacheDir, "remap-");
            Path temporary = staging.resolve("game.jar");
            try {
                remap(temporary);
                if (!isUsable(temporary)) throw new IOException("Invalid remap output for " + jarSource);
                FileSystemUtil.replaceFile(temporary, mappedJar);
                return mappedJar;
            } finally {
                Files.deleteIfExists(temporary);
                Files.deleteIfExists(staging);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot remap game JAR " + jarSource, e);
        }
    }

    private static boolean isUsable(Path path) throws IOException {
        if (!Files.isRegularFile(path)) return false;
        try (JarFile jar = new JarFile(path.toFile())) {
            return jar.size() > 0;
        } catch (ZipException invalid) {
            LOGGER.warn("Rebuilding invalid mapped JAR {}", path);
            return false;
        }
    }

    private void remap(Path target) throws IOException {
        LOGGER.info("Remapping {} with TinyRemapper", jarSource);
        TinyRemapper remapper = TinyRemapper.newRemapper().withMappings(mappings)
                .ignoreConflicts(true).checkPackageAccess(true).build();
        try (OutputConsumerPath output = new OutputConsumerPath.Builder(target).build()) {
            output.addNonClassFiles(jarSource, NonClassCopyMode.UNCHANGED, remapper);
            remapper.readInputs(jarSource);
            remapper.apply(output);
        } finally {
            remapper.finish();
        }
    }
}
