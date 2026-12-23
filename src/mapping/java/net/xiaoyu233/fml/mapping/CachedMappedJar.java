package net.xiaoyu233.fml.mapping;

import com.google.common.hash.Hashing;
import net.fabricmc.tinyremapper.IMappingProvider;
import net.fabricmc.tinyremapper.NonClassCopyMode;
import net.fabricmc.tinyremapper.OutputConsumerPath;
import net.fabricmc.tinyremapper.TinyRemapper;
import net.fabricmc.tinyremapper.TinyUtils;
import net.xiaoyu233.fml.util.MITEReleaseReader;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.moddedmite.fishloader.config.FileReplacement;
import org.moddedmite.fishloader.mapping.MappedGame;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.jar.JarFile;
import java.util.zip.ZipException;

public class CachedMappedJar {
    private static final Logger LOGGER = LogManager.getLogger("GameRemapper");
    private final Path jarSource;
    private final Path cacheDir;
    private final IMappingProvider mappings;
    private final String fingerprint;

    public CachedMappedJar(Path jarSource, IMappingProvider provider, File minecraftDir) throws IOException {
        this(jarSource, new MappingSnapshot(provider), minecraftDir.toPath());
    }

    private CachedMappedJar(Path jarSource, MappingSnapshot snapshot, Path home) throws IOException {
        this(jarSource, snapshot, snapshot.fingerprint, home);
    }

    private CachedMappedJar(Path jarSource, IMappingProvider mappings, String fingerprint, Path home) throws IOException {
        this.jarSource = jarSource;
        this.mappings = mappings;
        this.fingerprint = fingerprint;
        this.cacheDir = home.resolve(MappedGame.CACHE_DIR).resolve("remappedJars");
        Files.createDirectories(cacheDir);
    }

    /** Fingerprint the exact input once. Only parse Tiny mappings on an actual remap. */
    public static CachedMappedJar fromTiny(Path source, InputStream input, Path home) throws IOException {
        byte[] bytes = input.readAllBytes();
        String key = "tiny:official:named:" + Hashing.sha256().hashBytes(bytes);
        return new CachedMappedJar(source, target -> {
            try (var reader = new BufferedReader(new InputStreamReader(new ByteArrayInputStream(bytes), StandardCharsets.UTF_8))) {
                TinyUtils.createTinyMappingProvider(reader, "official", "named").load(target);
            } catch (IOException e) {
                throw new UncheckedIOException("Cannot read Tiny mappings", e);
            }
        }, key, home);
    }

    public Path ensureJarMapped() {
        return map().jar();
    }

    public MappedGame map() {
        try (InputStream tools = CachedMappedJar.class.getResourceAsStream("remap-tools.txt")) {
            if (tools == null) throw new IOException("Missing remap-tools.txt");
            var sourceHash = com.google.common.io.Files.asByteSource(jarSource.toFile()).hash(Hashing.sha256());
            var key = Hashing.sha256().newHasher().putBytes(sourceHash.asBytes())
                    .putBytes(Hashing.sha256().hashBytes(tools.readAllBytes()).asBytes())
                    .putUnencodedChars(fingerprint).hash();
            String release = MITEReleaseReader.fromJar(jarSource);
            Path mappedJar = cacheDir.resolve(release + "-" + key.toString().substring(0, 12) + ".jar");
            if (isUsable(mappedJar)) {
                LOGGER.info("Found mapped jar cache");
                return new MappedGame(mappedJar, true);
            }

            // TinyRemapper opens its output as a ZIP filesystem. Publish only after it has closed.
            Path staging = Files.createTempDirectory(cacheDir, "remap-");
            Path temporary = staging.resolve("game.jar");
            try {
                remap(temporary);
                if (!isUsable(temporary)) throw new IOException("Invalid remap output for " + jarSource);
                FileReplacement.replace(temporary, mappedJar);
                return new MappedGame(mappedJar, false);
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
