package org.moddedmite.fishloader;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.nio.file.Files;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.assertj.core.api.Assertions.assertThat;
import static org.moddedmite.fishloader.GameFixture.*;
import static org.moddedmite.fishloader.GameProcess.*;

class MixinTest {
    @Test
    void client() throws Exception {
        verify("client", "client", "auto", false, "", true, false);
    }

    @Test
    void server() throws Exception {
        // Request both features to prove they cannot activate on a server.
        verify("server", "server", "auto", true, "fish-resource", false, false);
    }

    @Test
    void terrain() throws Exception {
        verify("terrain", "client", "auto", true, "", true, true);
    }

    @Test
    void minimalServer() throws Exception {
        verify("minimalServer", "server", "auto", false, "fish-fixes,fish-debug,fish-performance", false, false);
    }

    @ParameterizedTest
    @CsvSource({
            "opengl, opengl, '', true, false",
            "vulkan, vulkan, '', true, true",
            "noVideo, auto, fish-video, false, true",
            "noTerrain, vulkan, fish-terrain, true, false",
            "noConfig, auto, fish-config-ui, true, true",
            "noSkin, auto, fish-skin, true, true",
            "noMenu, auto, fish-menu, true, true",
            "noPerformance, auto, fish-performance, true, true",
            "noFixes, auto, fish-fixes, true, true",
            "noDebug, auto, fish-debug, true, true",
            "classic, auto, 'fish-video,fish-terrain', false, false"
    })
    void clientModules(String variant, String renderer, String disabled, boolean video, boolean terrain) throws Exception {
        verify(variant, "client", renderer, true, disabled, video, terrain);
    }

    private void verify(String variant, String side, String renderer, boolean budget, String disabled,
                        boolean video, boolean terrain) throws Exception {
        var report = BUILD.resolve("reports/mixins/" + variant + ".tsv");
        Files.deleteIfExists(report);
        var properties = new HashMap<String, Object>();
        properties.put("minecraft.path", GAME);
        properties.put("mixin.debug.countInjections", true);
        var modules = new LinkedHashSet<>(List.of("fish-mite", "fish-handshake", "fish-id-extend",
                "fish-fixes", "fish-debug", "fish-performance"));
        if (side.equals("client")) modules.addAll(List.of("fish-resource", "fish-config-ui", "fish-skin", "fish-menu"));
        modules.removeAll(List.of(disabled.split(",")));
        if (video) modules.add("fish-video");
        if (terrain) modules.add("fish-terrain");
        properties.put("probe.modules", String.join(",", modules));
        properties.put("probe.report", report);
        properties.put("fish.vulkan.terrainBudget", budget);
        properties.put("fish.renderer", renderer);
        properties.put("fabric.debug.disableModIds", disabled);
        var dir = BUILD.resolve("smoke/mixins").resolve(variant);
        if (!modules.contains("fish-fixes") || !modules.contains("fish-debug")) {
            Files.createDirectories(dir.resolve("config"));
            Files.writeString(dir.resolve("config/fishmodloader.json"), """
                    {"Fix":{"TNTFix":false},"Debug":{"dev_env":false,"profileStartup":true,
                    "DumpClass":{"dumpClass":true,"dumpPrefix":"probe.never"}}}
                    """);
        }
        if (side.equals("client") && !video) {
            Files.createDirectories(dir.resolve("config"));
            Files.writeString(dir.resolve("config/fish-video.json"), "{\"fpsLimit\":144}");
            properties.put("probe.expectCap", 144);
        }
        run(dir, classpath(side), properties, "smoke.MixinProbe", side);
        assertThat(report).isRegularFile();
        if (variant.equals("terrain") || variant.equals("server")) {
            var unpacked = report.resolveSibling(variant + "-unpacked.tsv");
            properties.put("probe.report", unpacked);
            runUnpacked(dir.resolveSibling(variant + "-unpacked"), side, properties, "smoke.MixinProbe", side);
            assertEquals(-1L, Files.mismatch(report, unpacked), "Packaged and unpacked Mixin results differ");
        }
    }
}
