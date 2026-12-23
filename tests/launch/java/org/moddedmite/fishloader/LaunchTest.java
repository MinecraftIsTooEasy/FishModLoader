package org.moddedmite.fishloader;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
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
        Path dir = BUILD.resolve("smoke/loader").resolve(side);
        // Keep the game path relative while its classpath entry is absolute.
        var output = run(dir, classpath(side), Map.of(
                "minecraft.path", dir.relativize(GAME),
                "fml.dli.main", "smoke.LaunchProbe",
                "fml.dli.env", side,
                "fml.dli.config", FIXTURES.resolve("launch.cfg"),
                "fabric.addMods", lifecycleMod(dir)
        ), "net.xiaoyu233.fml.relaunch.DevLaunchInjector", "cli");
        output.expect("Launch probe passed on " + side, "Public API verified on " + side.toUpperCase(java.util.Locale.ROOT));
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
        if (descriptor.equals("fml.mod.json")) {
            Files.writeString(mod.resolve("fabric.mod.json"), "invalid lower priority metadata");
        }
        Path marker = dir.resolve("preLaunch.json");
        boolean modern = descriptor.equals("fish.mod.json");
        var output = run(dir, System.getProperty("probe.loader"), Map.of(
                "probe.server.marker", marker, "fabric.addMods", mod,
                "fabric.debug.disableModIds", modern ? "fish-legacy" : ""
        ), "net.xiaoyu233.fml.relaunch.server.JarMain");
        if (modern) output.expect("Builtin discovery fish-legacy: disabled");
        assertTrue(Files.isRegularFile(marker), "Missing server preLaunch marker");
        assertFalse(Files.exists(dir.resolve("config/fish-video.json")));
    }
}
