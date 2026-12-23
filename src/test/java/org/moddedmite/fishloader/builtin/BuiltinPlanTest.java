package org.moddedmite.fishloader.builtin;

import net.fabricmc.api.EnvType;
import net.fabricmc.loader.impl.discovery.*;
import net.fabricmc.loader.impl.metadata.BuiltinModMetadata;
import net.fabricmc.loader.impl.metadata.DependencyOverrides;
import net.fabricmc.loader.impl.metadata.VersionOverrides;
import net.fabricmc.loader.impl.util.Arguments;
import net.fabricmc.loader.impl.util.SystemProperties;
import net.xiaoyu233.fml.util.Constants;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junitpioneer.jupiter.SetSystemProperty;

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

    private List<ModCandidate> solve(BuiltinPlan plan, Path... external) throws Exception {
        var loader = new ModCandidate.BuiltinMod(List.of(root), new BuiltinModMetadata.Builder("fishloader", Constants.VERSION).build());
        var discoverer = new ModDiscoverer(new VersionOverrides(), new DependencyOverrides(root), CLIENT, false, List.of(loader), plan);
        for (var dir : external) {
            var args = new Arguments();
            args.put(Arguments.ADD_MODS, dir.toString());
            discoverer.addCandidateFinder(new ArgumentModCandidateFinder(false, args));
        }
        Map<String, Set<ModCandidate>> inactive = new HashMap<>();
        var candidates = discoverer.discoverMods(inactive);
        assertTrue(Collections.disjoint(inactive.keySet(), plan.decisions().keySet()));
        return ModResolver.resolve(candidates, CLIENT, inactive);
    }

    @Test
    void ordersByDepthThenId() throws Exception {
        var catalog = catalog(module("early", "late"), module("late", "java"), module("base", "fishloader"),
                module("after", "early"), module("also", "base"));
        var plan = plan(catalog, CLIENT);
        assertEquals(List.of("base", "late", "also", "early", "after"), plan.activeIds());
        assertThrows(UnsupportedOperationException.class, () -> plan.decisions().clear());
        assertEquals(7, solve(plan).size());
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
    void checksApplicabilityBeforeRequiredFlag() throws Exception {
        var catalog = catalog(module("gui", "java").replace("false", "true")
                .replace("\"environment\":\"*\"", "\"environment\":\"client\",\"miteReleases\":[1]"));
        assertThrows(IllegalArgumentException.class, () -> plan(catalog, CLIENT, "gui"));
        assertThrows(IllegalArgumentException.class, () -> plan(catalog, SERVER, "java"));
        var server = plan(catalog, SERVER, "gui");
        assertEquals("wrong-side", server.decisions().get("gui"));
        assertTrue(server.activeIds().isEmpty());
        assertTrue(server.reservedIds().contains("gui"));
        var other = new BuiltinPlan(catalog, CLIENT, 2, Set.of("gui"));
        assertEquals("unsupported-release", other.decisions().get("gui"));
        assertEquals(server.gamePackages(), plan(catalog, CLIENT).gamePackages());
    }

    @Test
    void forwardsMetadataAndSide() throws Exception {
        String name = "org.moddedmite.fishloader.builtin.gui.game.Entrypoint";
        var plan = plan(catalog(module("gui", "java").replace("\"environment\":\"*\"", "\"environment\":\"client\"")
                .replace("[]", "[\"gui.mixins.json\"]").replace("{}", "{\"main\":[\"" + name + "\"]}")), CLIENT);
        var info = solve(plan).stream().filter(mod -> mod.getId().equals("gui")).findFirst().orElseThrow().getMetadata();
        assertEquals(List.of("gui.mixins.json"), info.getMixinConfigs(CLIENT));
        assertTrue(info.getMixinConfigs(SERVER).isEmpty());
        assertFalse(info.loadsInEnvironment(SERVER));
        assertEquals(Set.of("main"), info.getEntrypointKeys());
        assertEquals(name, info.getEntrypoints("main").getFirst().getValue());
        assertEquals("default", info.getEntrypoints("main").getFirst().getAdapter());
        assertThrows(UnsupportedOperationException.class, () -> info.getEntrypoints("main").clear());
    }

    @Test
    void rejectsIncompatiblePreselectedVersion() throws Exception {
        var catalog = catalog(module("sample", "fishloader").replace("\"fishloader\":\"*\"", "\"fishloader\":\">=99\""));
        var error = assertThrows(ModResolutionException.class, () -> solve(plan(catalog, CLIENT)));
        assertTrue(error.getMessage().contains("sample") && error.getMessage().contains("fishloader"));
    }

    @Test
    @SetSystemProperty(key = SystemProperties.DEBUG_REPLACE_VERSION, value = "sample:999")
    void rejectsVersionOverrideOfLockedBuiltin() throws Exception {
        var plan = plan(catalog(module("sample", "fishloader")), CLIENT);
        assertThrows(IllegalArgumentException.class, () -> solve(plan));
    }

    @Test
    void rejectsDependencyOverrideOfLockedBuiltin() throws Exception {
        var plan = plan(catalog(module("sample", "fishloader")), CLIENT);
        Files.writeString(root.resolve("fabric_loader_dependencies.json"), """
                {"version":1,"overrides":{"sample":{"-depends":{"fishloader":"*"}}}}
                """);
        assertThrows(IllegalArgumentException.class, () -> solve(plan));
    }

    @Test
    void externalDependencyRemainsHardWhenDisabled() throws Exception {
        var catalog = catalog(module("sample", "fishloader"));
        var dir = Files.createDirectories(root.resolve("external"));
        Files.writeString(dir.resolve("fish.mod.json"), """
                {"schemaVersion":1,"id":"external","version":"1.0.0","depends":{"sample":"*"}}
                """);
        assertEquals(4, solve(plan(catalog, CLIENT), dir).size());
        assertThrows(ModResolutionException.class, () -> solve(plan(catalog, CLIENT, "sample"), dir));
    }

    @ParameterizedTest
    @ValueSource(strings = {"\"id\":\"sample\"", "\"id\":\"other\",\"provides\":[\"sample\"]"})
    void rejectsReservedNamesBeforeSideAndDisableFiltering(String identity) throws Exception {
        var catalog = catalog(module("sample", "fishloader"));
        Path dir = Files.createDirectories(root.resolve("collision"));
        Files.writeString(dir.resolve("fish.mod.json"), """
                {"schemaVersion":1,%s,"version":"1.0.0","environment":"server"}
                """.formatted(identity));
        var error = assertThrows(ModResolutionException.class, () -> solve(plan(catalog, CLIENT, "sample", "other"), dir));
        Throwable cause = error;
        while (cause.getCause() != null) cause = cause.getCause();
        assertTrue(cause.getMessage().contains("sample") && cause.getMessage().contains("collision"));
    }

    @Test
    void validatesClientConditions() throws IOException {
        String module = module("terrain", "fishloader").replace("\"environment\":\"*\"",
                "\"environment\":\"client\",\"condition\":\"terrainBudgetRequested\"");
        var catalog = catalog(module);
        assertEquals("wrong-side", plan(catalog, SERVER).decisions().get("terrain"));
        assertThrows(IOException.class, () -> catalog(module.replace("terrainBudgetRequested", "unknown")));
        assertThrows(IOException.class, () -> catalog(module.replace("client", "server")));
        assertThrows(IOException.class, () -> catalog(module.replace("client", "*")));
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

    @Test
    void assignsLegacyMixinsAndClassLoadersToTheirModules() {
        var catalog = BuiltinCatalog.load();
        var mite = catalog.modules().stream().filter(mod -> mod.id().equals("fish-mite")).findFirst().orElseThrow();
        assertEquals(List.of(Constants.LOADER_MIXINS, "fish.mite.mixins.json"), mite.mixins());
        var plan = plan(catalog, SERVER);
        assertTrue(plan.legacyGameClasses().contains("net.xiaoyu233.fml.reload.transform.util.BlockAccessor"));
        assertFalse(plan.legacyGameClasses().contains("net.xiaoyu233.fml.util.EnumExtends"));
        assertEquals(plan.legacyGameClasses(), plan(catalog, CLIENT, "fish-video").legacyGameClasses());

        var declaration = module("sample", "fishloader").replace("\"mixins\"",
                "\"legacyClasses\":{\"net.xiaoyu233.fml.TestBridge\":\"knot\"},\"mixins\"");
        assertThrows(IOException.class, () -> catalog(declaration, declaration.replace("sample", "second")));
        assertThrows(IOException.class, () -> catalog(declaration.replace("net.xiaoyu233.fml", "net.minecraft")));
        assertThrows(IOException.class, () -> catalog(declaration.replace("TestBridge", "")));
        assertThrows(IOException.class, () -> catalog(declaration.replace("knot", "unknown")));
    }

    @Test
    void rejectsInvalidDeclarations() {
        var valid = module("sample", "java");
        for (String invalid : List.of(valid.replace("\"mod\"", "\"discovery\""),
                valid.replace("false", "\"false\""), valid.replace("\"mixins\"", "\"condition\""),
                valid.replace("[]", "[\"../bad.json\"]"), valid.replace("{}", "{\"main\":[\"external.Loader\"]}"),
                valid.replace("{}", "{\"main\":[\"org.moddedmite.fishloader.builtin.sample.game.Foo::init\"]}"))) {
            assertThrows(IOException.class, () -> catalog(invalid));
        }
        var settings = valid.replace("\"mixins\"", """
                "settings":[{"key":"Test.flag","default":true,"comment":"ok"}],"mixins"
                """);
        assertThrows(IOException.class, () -> catalog(settings.replace("true", "\"true\"")));
        assertThrows(IOException.class, () -> catalog(settings.replace("\"comment\"", "\"file\"")));
        var duplicate = valid.replace("[]", "[\"duplicate.json\"]");
        assertThrows(IOException.class, () -> catalog(duplicate, duplicate.replace("sample", "second")));
    }
}
