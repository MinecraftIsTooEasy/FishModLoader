package org.moddedmite.fishloader;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.moddedmite.fishloader.GameFixture.*;
import static org.moddedmite.fishloader.GameProcess.*;

class LaunchTest {
    @Test
    void client() throws Exception {
        launch("client");
    }

    @Test
    void server() throws Exception {
        launch("server");
    }

    private void launch(String side) throws Exception {
        String ric = System.getProperty("probe.ricJar");
        boolean preload = Boolean.getBoolean("probe.preload");
        String scenario = ric == null ? "loader" : preload ? "ric" : "ric-lazy";
        Path dir = BUILD.resolve("smoke").resolve(scenario).resolve(side);
        if (ric != null) {
            Files.createDirectories(dir.resolve("config"));
            Files.writeString(dir.resolve("config/RustedIronCore.json"), """
                    {"config_version":1,"PreLoadGameObjects":{"value":%s}}
                    """.formatted(preload));
        }
        // Keep the game path relative while its classpath entry is absolute.
        var output = run(dir, classpath(side), Map.of(
                "minecraft.path", dir.relativize(GAME),
                "fml.dli.main", "smoke.LaunchProbe",
                "fml.dli.env", side,
                "fml.dli.config", FIXTURES.resolve("launch.cfg"),
                "probe.ric", ric != null,
                "probe.preload", preload,
                "probe.classes", System.getProperty("probe.classes"),
                "fabric.addMods", ric == null ? FIXTURES.resolve("lifecycle").toString() : ric
        ), "net.xiaoyu233.fml.relaunch.DevLaunchInjector", "cli");
        output.expect("Launch probe passed on " + side);
    }

    @ParameterizedTest
    @ValueSource(strings = {"fml.mod.json", "fabric.mod.json", "fish.mod.json"})
    void jarServer(String descriptor, @TempDir Path dir) throws Exception {
        // New metadata can still reference legacy APIs with both fallback formats disabled.
        Files.copy(GAME, dir.resolve(GAME.getFileName()));
        Path mod = dir.resolve("mods/probe");
        Files.createDirectories(mod.resolve("smoke"));
        Files.copy(CLASSES.resolve("smoke/JarServerProbe.class"), mod.resolve("smoke/JarServerProbe.class"));
        Files.copy(FIXTURES.resolve("server/fml.mod.json"), mod.resolve(descriptor));
        Path marker = dir.resolve("preLaunch.json");
        boolean modern = descriptor.equals("fish.mod.json");
        var output = run(dir, System.getProperty("probe.loader"), Map.of(
                "probe.server.marker", marker, "fabric.addMods", mod,
                "fabric.debug.disableModIds", modern ? "fish-legacy" : ""
        ), "net.xiaoyu233.fml.relaunch.server.JarMain");
        if (modern) output.expect("Builtin discovery fish-legacy: disabled");
        assertThat(marker).as("Standalone server preLaunch marker").isRegularFile();
        assertThat(dir.resolve("config/fish-video.json")).doesNotExist();
    }

    @Test
    void resources() throws Exception {
        String mods = FIXTURES.resolve("resourcesMod") + File.pathSeparator + FIXTURES.resolve("resourcesOverride");
        var output = run(BUILD.resolve("smoke/resources"), classpath("client"),
                Map.of("minecraft.path", GAME, "fabric.addMods", mods), "smoke.ResourceProbe");
        output.expect("Resource probe passed");
        var unpacked = runUnpacked(BUILD.resolve("smoke/resources-unpacked"), "client",
                Map.of("minecraft.path", GAME, "fabric.addMods", mods,
                        "fabric.debug.disableModIds", "fish-config-ui"), "smoke.ResourceProbe");
        unpacked.expect("Resource probe passed");
        unpacked.expect("Builtin mod fish-config-ui: disabled");
    }

    @Test
    @EnabledIfSystemProperty(named = "probe.ricJar", matches = ".+")
    void registration(@TempDir Path mod) throws Exception {
        Files.createDirectories(mod.resolve("smoke"));
        try (var classes = Files.newDirectoryStream(CLASSES.resolve("smoke"), "RegistrationSmoke*.class")) {
            for (var file : classes) Files.copy(file, mod.resolve("smoke").resolve(file.getFileName()));
        }
        Files.copy(FIXTURES.resolve("registration/fish.mod.json"), mod.resolve("fish.mod.json"));
        String mods = String.join(File.pathSeparator, mod.toString(), FIXTURES.resolve("lifecycle").toString(),
                System.getProperty("probe.ricJar"));
        var output = run(BUILD.resolve("smoke/registration"), mod + File.pathSeparator + classpath("server"),
                Map.of("minecraft.path", GAME, "fabric.addMods", mods), "smoke.RegistrationLauncher");
        output.expect("Registration probe passed");
    }
}
