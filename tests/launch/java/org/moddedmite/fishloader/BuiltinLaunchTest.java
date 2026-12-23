package org.moddedmite.fishloader;

import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.provider.CsvSource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.moddedmite.fishloader.GameProcess.*;

class BuiltinLaunchTest {
    @ParameterizedTest
    @ValueSource(strings = {"net.xiaoyu233.fml.config.ModConfig", "net.xiaoyu233.fml.config.Configs", "net.xiaoyu233.fml.config.LoaderConfig",
            "net.xiaoyu233.fml.FishLoader", "net.xiaoyu233.fml.FishModLoader",
            "net.xiaoyu233.fml.classloading.dump.ClassDumper",
            "org.moddedmite.fishloader.builtin.fixes.FixSettings",
            "org.moddedmite.fishloader.config.VideoSettings", "net.xiaoyu233.fml.config.VideoOption"})
    void firstConfigAccess(String first, @TempDir Path dir) throws Exception {
        run(dir, classpath("server"), Map.of(), "smoke.BuiltinSettingsProbe", first);
    }

    @ParameterizedTest
    @CsvSource({"client,true", "server,true", "client,false", "server,false"})
    void lifecycle(String side, boolean enabled) throws Exception {
        Path dir = BUILD.resolve("smoke/builtin/" + side + "-" + enabled);
        Path external = Files.createDirectories(dir.resolve("external"));
        Path fixture = FIXTURES.resolve("lifecycle");
        Files.createDirectories(external.resolve("smoke"));
        Files.copy(Path.of(System.getProperty("probe.apiClasses"), "smoke/ApiProbe.class"),
                external.resolve("smoke/ApiProbe.class"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        for (String file : new String[]{"smoke.accesswidener", "smoke.mixins.json", "fish.mod.json"}) {
            String content = Files.readString(fixture.resolve(file));
            if (file.equals("fish.mod.json")) {
                content = content.replace("\"main\": [", "\"main\": [\"smoke.ApiProbe\", ");
            }
            if (enabled && file.equals("fish.mod.json")) {
                content = content.replace("\"depends\": {", "\"depends\": {\"fish-probe\": \">=4\",");
            }
            Files.writeString(external.resolve(file), content);
        }
        String cp = classpath(side).replace(System.getProperty("probe.loader"), System.getProperty("probe.builtinJar"));
        String output = run(dir, cp, Map.of(
                "minecraft.path", dir.relativize(GAME),
                "fml.dli.main", "smoke.LaunchProbe",
                "fml.dli.env", side,
                "fml.dli.config", FIXTURES.resolve("launch.cfg"),
                "probe.classes", System.getProperty("probe.classes"),
                "probe.builtin", enabled,
                "fabric.debug.disableModIds", enabled ? "" : "fish-probe",
                "fabric.addMods", external
        ), "net.xiaoyu233.fml.relaunch.DevLaunchInjector", "cli");
        assertTrue(output.contains("Launch probe passed on " + side));
        assertTrue(output.contains("Public API verified on " + side.toUpperCase(java.util.Locale.ROOT)));
        assertTrue(output.contains("Builtin mod fish-probe: " + (enabled ? "active" : "disabled")));
    }
}
