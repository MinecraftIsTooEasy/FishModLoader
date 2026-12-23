package org.moddedmite.fishloader.builtin;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class BuiltinCatalogTest {
    private static final String INDEX = """
            {"schema":1,"modules":["sample/discovery.json"]}
            """;
    private static final String MODULE = """
            {"schema":1,"id":"sample","kind":"discovery","defaultEnabled":true,"fallbacks":[
                {"name":"low.json","priority":2,"warning":"deprecated"},
                {"name":"high.json","priority":90,"warning":"compatibility"}]}
            """;
    @TempDir Path root;

    private void write(String json) throws IOException {
        Files.writeString(Files.createDirectories(root.resolve("sample")).resolve("discovery.json"), json);
    }

    @Test
    void readsGeneratedResourcesSeparatelyFromClasses() {
        assertEquals(List.of("fish.mod.json", "fml.mod.json", "fabric.mod.json"), DiscoveryPolicy.load().names());
    }

    @Test
    void missingIndexDoesNotFallBackToClasspath() {
        String key = "fishloader.builtinResources";
        String previous = System.setProperty(key, root.toString());
        try {
            var error = assertThrows(IllegalStateException.class, DiscoveryPolicy::load);
            assertTrue(error.getMessage().contains("index.json"));
        } finally {
            if (previous == null) System.clearProperty(key);
            else System.setProperty(key, previous);
        }
    }

    @Test
    void validatesPrioritiesAcrossModules() throws IOException {
        write(MODULE);
        Path extra = Files.createDirectories(root.resolve("extra")).resolve("discovery.json");
        Files.writeString(extra, MODULE.replace("sample", "extra").replace("low.json", "more.json"));
        String index = INDEX.replace("]", ",\"extra/discovery.json\"]");
        var error = assertThrows(IOException.class, () -> BuiltinCatalog.parse(index, root));
        assertTrue(error.getMessage().contains("Duplicate priority 2"));
    }

    @Test
    void sortsAndFreezesEachPlan() throws Exception {
        write(MODULE);
        var rules = BuiltinCatalog.parse(INDEX, root).rules();
        var ids = new HashSet<>(Set.of("sample"));
        var disabled = new DiscoveryPolicy(rules, ids);
        ids.clear();
        var active = new DiscoveryPolicy(rules, ids);
        assertTrue(disabled.disabled("sample"));
        assertEquals(List.of("fish.mod.json"), disabled.names());
        assertEquals(List.of("fish.mod.json", "high.json", "low.json"), active.names());
        assertEquals(Set.copyOf(active.names()), disabled.knownNames());
        assertNull(disabled.warning("low.json"));
        assertEquals("compatibility", active.warning("high.json"));
        assertThrows(UnsupportedOperationException.class, () -> active.names().clear());
        assertThrows(UnsupportedOperationException.class, () -> disabled.knownNames().clear());
    }

    @ParameterizedTest
    @ValueSource(strings = {"../sample/discovery.json", "sample//discovery.json", "/sample/discovery.json",
            "sample/unknown.json", "sample/../discovery.json", "Sample/discovery.json"})
    void rejectsInvalidIndexPaths(String path) throws Exception {
        write(MODULE);
        var error = assertThrows(IOException.class, () -> BuiltinCatalog.parse(INDEX.replace("sample/discovery.json", path), root));
        assertTrue(error.getMessage().contains("Invalid declaration path"));
    }

    @Test
    void rejectsMissingOrInvalidIndexEntries() throws Exception {
        assertThrows(IOException.class, () -> BuiltinCatalog.parse(INDEX, root));
        write(MODULE);
        assertThrows(IOException.class, () -> BuiltinCatalog.parse(INDEX.replace("1", "2"), root));
        assertThrows(IOException.class, () -> BuiltinCatalog.parse(INDEX.replace("]", ",\"sample/discovery.json\"]"), root));
        assertThrows(IOException.class, () -> BuiltinCatalog.parse(INDEX.replace("]}", "],\"extra\":true}"), root));
        assertTrue(BuiltinCatalog.parse("{\"schema\":1,\"modules\":[]}", root).rules().isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {"sample:other", "discovery:mod", "true:false", "true:\"true\"", "schema:unknown",
            "90:2", "90:100", "90:0", "90:1.5", "90:\"90\"", "high.json:low.json", "high.json:fish.mod.json",
            "high.json:../bad.json", "high.json:dir/bad.json", "deprecated:unknown", "warning:unknown"})
    void rejectsMalformedRules(String change) throws Exception {
        String[] parts = change.split(":");
        write(MODULE.replace(parts[0], parts[1]));
        var error = assertThrows(IOException.class, () -> BuiltinCatalog.parse(INDEX, root));
        assertTrue(error.getMessage().contains("discovery.json"));
    }
}
