package org.moddedmite.fishloader;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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
        verify(side, side, "", "auto", "debug", side.equals("client"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"client", "server"})
    void disablesLegacyMixins(String side) throws Exception {
        verify(side + "-modern", side, "fish-legacy", "auto", "off", false);
    }

    @ParameterizedTest
    @ValueSource(strings = {"grid", "voxel", "lighting", "compute", "water", "gi", "quality", "native", "native-water", "native-gi", "auto"})
    void activatesVoxelGrid(String mode) throws Exception {
        verify("rt-" + mode, "client", "", "vulkan", mode, true);
    }

    @ParameterizedTest
    @CsvSource({"vulkan,debug,fish-raytracing", "vulkan,unknown,''", "opengl,debug,''", "opengl,voxel,''", "opengl,water,''", "opengl,gi,''", "auto,auto,fish-raytracing"})
    void skipsTerrainLighting(String renderer, String mode, String disabled) throws Exception {
        verify("rt-" + renderer + "-" + mode, "client", disabled, renderer, mode, false);
    }

    private void verify(String scenario, String side, String disabled, String renderer, String mode,
                        boolean expectRayTracing) throws Exception {
        var report = BUILD.resolve("reports/mixins/" + scenario + ".tsv");
        Files.deleteIfExists(report);
        run(BUILD.resolve("smoke/mixins").resolve(scenario), classpath(side), Map.of(
                "probe.noLegacy", disabled.equals("fish-legacy"),
                "fish.debug.disableModIds", disabled,
                "probe.expectRayTracing", expectRayTracing,
                "fish.rt.mode", mode,
                "minecraft.path", GAME,
                "mixin.debug.countInjections", true,
                "probe.report", report,
                "fish.vulkan.terrainBudget", true,
                "fish.renderer", renderer
        ), "smoke.MixinProbe", side);
        assertTrue(Files.isRegularFile(report), report::toString);
    }
}
