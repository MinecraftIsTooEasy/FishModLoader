package org.moddedmite.fishloader;

import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.provider.CsvSource;

import java.nio.file.Path;
import java.util.Map;

import static org.moddedmite.fishloader.GameFixture.*;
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
        Path external = lifecycleMod(dir, enabled);
        String cp = classpath(side).replace(System.getProperty("probe.loader"), System.getProperty("probe.builtinJar"));
        var output = run(dir, cp, Map.of(
                "minecraft.path", dir.relativize(GAME),
                "fml.dli.main", "smoke.LaunchProbe",
                "fml.dli.env", side,
                "fml.dli.config", FIXTURES.resolve("launch.cfg"),
                "probe.classes", System.getProperty("probe.classes"),
                "probe.builtin", enabled,
                "fabric.debug.disableModIds", enabled ? "" : "fish-probe",
                "fabric.addMods", external
        ), "net.xiaoyu233.fml.relaunch.DevLaunchInjector", "cli");
        output.expect("Launch probe passed on " + side);
        output.expect("Public API verified on " + side.toUpperCase(java.util.Locale.ROOT));
        output.expect("Builtin mod fish-probe: " + (enabled ? "active" : "disabled"));
    }
}
