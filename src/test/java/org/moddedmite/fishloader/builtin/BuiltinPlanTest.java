package org.moddedmite.fishloader.builtin;

import net.fabricmc.api.EnvType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import static net.fabricmc.api.EnvType.CLIENT;
import static net.fabricmc.api.EnvType.SERVER;
import static org.junit.jupiter.api.Assertions.*;

class BuiltinPlanTest {
    @TempDir Path root;

    private static String module(String id, String target) {
        return """
                {"schema":1,"id":"%s","kind":"mod","required":false,"environment":"*",
                 "depends":{"%s":"*"},"mixins":[],"entrypoints":{}}
                """.formatted(id, target);
    }

    private BuiltinCatalog catalog(String... modules) throws IOException {
        List<String> paths = new ArrayList<>();
        for (String json : modules) {
            String id = com.google.gson.JsonParser.parseString(json).getAsJsonObject().get("id").getAsString();
            Files.writeString(Files.createDirectories(root.resolve(id)).resolve("builtin.json"), json);
            paths.add("\"" + id + "/builtin.json\"");
        }
        return BuiltinCatalog.parse("{\"schema\":1,\"modules\":[" + String.join(",", paths) + "]}", root);
    }

    private BuiltinPlan plan(BuiltinCatalog catalog, EnvType side, String... disabled) {
        return new BuiltinPlan(catalog, side, 1, Set.of(disabled));
    }

    @Test
    void ordersByDepthThenId() throws Exception {
        var catalog = catalog(module("early", "late"), module("late", "java"), module("base", "fishloader"),
                module("after", "early"), module("also", "base"));
        var plan = plan(catalog, CLIENT);
        assertEquals(List.of("base", "late", "also", "early", "after"), plan.activeIds());
        assertThrows(UnsupportedOperationException.class, () -> plan.decisions().clear());
    }

    @Test
    void rejectsCyclesAndMissingOrInactiveDependencies() throws Exception {
        var chain = module("aa", "bb");
        var next = module("bb", "cc");
        var cycle = catalog(chain, next, module("cc", "aa"));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> plan(cycle, CLIENT))
                .getMessage().contains("aa -> bb -> cc -> aa"));
        var missing = catalog(chain, next);
        assertTrue(assertThrows(IllegalArgumentException.class, () -> plan(missing, SERVER))
                .getMessage().contains("aa -> bb -> cc"));
        var disabled = catalog(chain, next, module("cc", "fishloader"));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> plan(disabled, CLIENT, "cc"))
                .getMessage().contains("aa -> bb -> cc"));
        var wrongSide = catalog(chain, module("bb", "java").replace("\"environment\":\"*\"", "\"environment\":\"client\""));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> plan(wrongSide, SERVER)).getMessage().contains("wrong-side"));
    }

    @Test
    void disablesLegacyDiscoveryAndGameClassesTogether() {
        var catalog = BuiltinCatalog.load();
        String bus = "net.xiaoyu233.fml.reload.event.MITEEvents";
        for (var side : EnvType.values()) {
            var enabled = plan(catalog, side);
            assertTrue(enabled.activeIds().contains("fish-legacy"));
            assertTrue(enabled.legacyGameClasses().contains(bus));
            assertEquals(List.of("fish.mod.json", "fml.mod.json", "fabric.mod.json"), enabled.discovery().names());
            var disabled = plan(catalog, side, "fish-legacy");
            assertFalse(disabled.activeIds().contains("fish-legacy"));
            assertFalse(disabled.legacyGameClasses().contains(bus));
            assertEquals(List.of("fish.mod.json"), disabled.discovery().names());
            assertTrue(disabled.legacyGameClasses().contains("net.xiaoyu233.fml.reload.utils.IdUtil"));
        }
    }

    @Test
    void enforcesShippedModuleRequirementsOnTheApplicableSide() {
        var catalog = BuiltinCatalog.load();
        for (var side : EnvType.values()) {
            for (String id : List.of("fish-mite", "fish-handshake", "fish-id-extend")) {
                var error = assertThrows(IllegalArgumentException.class, () -> plan(catalog, side, id));
                assertTrue(error.getMessage().contains("Cannot disable required module " + id));
            }
        }
        assertThrows(IllegalArgumentException.class, () -> plan(catalog, CLIENT, "fish-resource"));
        var server = plan(catalog, SERVER, "fish-resource");
        assertEquals("wrong-side", server.decisions().get("fish-resource"));
        assertEquals("wrong-side", server.decisions().get("fish-config-ui"));
        var client = plan(catalog, CLIENT, "fish-config-ui");
        assertEquals("disabled", client.decisions().get("fish-config-ui"));
        assertTrue(client.activeIds().containsAll(List.of("fish-mite", "fish-resource")));
    }
}
