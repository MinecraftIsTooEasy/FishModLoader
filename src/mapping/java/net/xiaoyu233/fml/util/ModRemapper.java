package net.xiaoyu233.fml.util;

import net.fabricmc.tinyremapper.NonClassCopyMode;
import net.fabricmc.tinyremapper.OutputConsumerPath;
import net.fabricmc.tinyremapper.TinyRemapper;
import net.fabricmc.tinyremapper.TinyUtils;
import net.fabricmc.tinyremapper.extension.mixin.MixinExtension;
import org.apache.logging.log4j.LogManager;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

public class ModRemapper {
    public static void main(String[] args) throws IOException {
        if (args.length != 3) {
            System.out.println("ModRemapper <InputModJar> <OutputModJar> <ReferenceClassesPath>");
            System.out.println("Use the class directory dumped from FishModLoader v1.5.0 without mods.");
            return;
        }
        File input = new File(args[0]);
        File reference = new File(args[2]);
        if (!input.isFile() || !reference.exists()) {
            throw new IOException("Missing input JAR or reference classes");
        }
        String resource = "/net/xiaoyu233/fml/migrate.tiny";
        try (var mappings = new BufferedReader(new InputStreamReader(
                Objects.requireNonNull(ModRemapper.class.getResourceAsStream(resource), resource),
                StandardCharsets.UTF_8))) {
            TinyRemapper remapper = TinyRemapper.newRemapper()
                    .checkPackageAccess(true)
                    .ignoreConflicts(true)
                    .extension(new MixinExtension())
                    .fixPackageAccess(true)
                    .withMappings(TinyUtils.createTinyMappingProvider(mappings, "left", "right"))
                    .build();
            Path output = Path.of(args[1]);
            try (OutputConsumerPath consumer = new OutputConsumerPath.Builder(output).build()) {
                consumer.addNonClassFiles(input.toPath(), NonClassCopyMode.UNCHANGED, remapper);
                remapper.readClassPath(reference.toPath());
                remapper.readInputs(input.toPath());
                remapper.apply(consumer);
            } finally {
                remapper.finish();
            }
            LogManager.getLogger("fishloader").info("Remapped mod to {}", output);
        }
    }
}
