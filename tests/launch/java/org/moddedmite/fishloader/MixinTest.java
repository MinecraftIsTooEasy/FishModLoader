package org.moddedmite.fishloader;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.file.Files;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.moddedmite.fishloader.GameFixture.*;
import static org.moddedmite.fishloader.GameProcess.*;

class MixinTest {
    @ParameterizedTest
    @ValueSource(strings = {"client", "server"})
    void appliesBuiltinMixins(String side) throws Exception {
        var report = BUILD.resolve("reports/mixins/" + side + ".tsv");
        Files.deleteIfExists(report);
        run(BUILD.resolve("smoke/mixins").resolve(side), classpath(side), Map.of(
                "minecraft.path", GAME,
                "mixin.debug.countInjections", true,
                "probe.report", report,
                "fish.vulkan.terrainBudget", true,
                "fish.renderer", "auto"
        ), "smoke.MixinProbe", side);
        assertTrue(Files.isRegularFile(report), report::toString);
    }
}
