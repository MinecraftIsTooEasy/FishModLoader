package org.moddedmite.fishloader.builtin;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.Strictness;
import net.fabricmc.loader.api.metadata.ModEnvironment;
import net.fabricmc.loader.impl.util.UrlUtil;

import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Read only the loader's own declarations, never resources contributed by mods. */
record BuiltinCatalog(List<Fallback> rules, List<BuiltinModule> modules) {
    private static final String ROOT = "META-INF/fishloader/builtins";
    private static final Gson JSON = new GsonBuilder().setStrictness(Strictness.STRICT).create();

    record Fallback(String module, String name, int priority, String warning) {}

    static Path resourceRoot() {
        Path source = UrlUtil.LOADER_CODE_SOURCE;
        String resources = System.getProperty("fishloader.builtinResources");
        return resources != null && Files.isDirectory(source) ? Path.of(resources).toAbsolutePath().normalize() : source;
    }

    static BuiltinCatalog load() {
        Path source = UrlUtil.LOADER_CODE_SOURCE;
        try {
            if (Files.isDirectory(source)) {
                return read(resourceRoot());
            }
            try (var jar = FileSystems.newFileSystem(source)) {
                return read(jar.getPath("/"));
            }
        } catch (IOException | RuntimeException e) {
            throw new IllegalStateException("Failed to load builtin catalog from " + source + ": " + e.getMessage(), e);
        }
    }

    private static BuiltinCatalog read(Path resources) throws IOException {
        Path root = resources.resolve(ROOT);
        return parse(Files.readString(root.resolve("index.json")), root);
    }

    static BuiltinCatalog parse(String index, Path root) throws IOException {
        var rules = new ArrayList<Fallback>();
        var names = new HashSet<>(Set.of(DiscoveryPolicy.PRIMARY));
        var priorities = new HashSet<Integer>();
        var modules = new ArrayList<BuiltinModule>();
        var ids = new HashSet<String>();
        var packages = new HashSet<String>();
        var configs = new HashMap<String, String>();
        var legacyClasses = new HashSet<String>();
        for (String path : declarations(index)) {
            Path file = root.resolve(path);
            String id = path.substring(0, path.indexOf('/'));
            try {
                require(ids.add(id), "Duplicate module " + id);
                require(!BuiltinPlan.PLATFORM.contains(id), "Reserved platform ID " + id);
                if (path.endsWith("/builtin.json")) {
                    var doc = JSON.fromJson(Files.readString(file), JsonObject.class);
                    var discovery = doc.remove("discovery");
                    var mod = BuiltinModule.parse(id, doc);
                    if (discovery != null) {
                        require(!mod.required() && mod.environment() == ModEnvironment.UNIVERSAL
                                && mod.releases().isEmpty(), "Discovery rules require an optional universal module");
                        var policy = discovery.getAsJsonObject();
                        require(policy.keySet().equals(Set.of("fallbacks")), "Invalid discovery fields");
                        addFallbacks(id, policy, rules, names, priorities);
                    }
                    require(packages.add(mod.gamePackage()), "Duplicate game package " + mod.gamePackage());
                    for (String name : mod.legacyClasses().keySet()) {
                        require(legacyClasses.add(name), "Duplicate legacy class " + name);
                    }
                    for (String config : mod.mixins()) {
                        String owner = configs.putIfAbsent(config, id);
                        require(owner == null, "Duplicate Mixin config " + config + " used by " + owner + " and " + id);
                    }
                    modules.add(mod);
                    continue;
                }
                var module = document(Files.readString(file), "schema", "id", "kind", "defaultEnabled", "fallbacks");
                require(id.equals(string(module.get("id"))), "Expected id " + id);
                require("discovery".equals(string(module.get("kind"))), "Expected kind discovery");
                require(module.getAsJsonPrimitive("defaultEnabled").isBoolean() && module.get("defaultEnabled").getAsBoolean(),
                        "defaultEnabled must be true");
                addFallbacks(id, module, rules, names, priorities);
            } catch (RuntimeException e) {
                throw new IOException("Invalid builtin declaration " + file + ": " + e.getMessage(), e);
            }
        }
        return new BuiltinCatalog(List.copyOf(rules), List.copyOf(modules));
    }

    private static void addFallbacks(String id, JsonObject module, List<Fallback> rules,
                                     Set<String> names, Set<Integer> priorities) {
        var fallbacks = module.getAsJsonArray("fallbacks");
        require(!fallbacks.isEmpty(), "Missing fallback rules");
        for (var value : fallbacks) {
            var rule = fallback(id, value.getAsJsonObject());
            require(names.add(rule.name()), "Duplicate metadata file " + rule.name());
            require(priorities.add(rule.priority()), "Duplicate priority " + rule.priority());
            rules.add(rule);
        }
    }

    private static List<String> declarations(String index) throws IOException {
        var paths = new ArrayList<String>();
        try {
            var catalog = document(index, "schema", "modules");
            for (var entry : catalog.getAsJsonArray("modules")) {
                String path = string(entry);
                require(path.matches("[a-z][a-z0-9_-]{1,63}/(?:discovery|builtin)[.]json"), "Invalid declaration path " + path);
                paths.add(path);
            }
        } catch (RuntimeException e) {
            throw new IOException("Invalid builtin index.json: " + e.getMessage(), e);
        }
        return paths;
    }

    private static Fallback fallback(String id, JsonObject rule) {
        require(rule.keySet().equals(Set.of("name", "priority", "warning")), "Invalid fallback fields " + rule.keySet());
        String name = string(rule.get("name"));
        require(name.matches("[a-zA-Z0-9_-][a-zA-Z0-9_.-]*"), "Invalid metadata file " + name);
        int priority = integer(rule.get("priority"));
        require(priority >= 1 && priority <= 99, "Invalid priority " + priority);
        String warning = string(rule.get("warning"));
        require(warning.equals("deprecated") || warning.equals("compatibility"), "Unknown warning " + warning);
        return new Fallback(id, name, priority, warning);
    }

    private static JsonObject document(String json, String... fields) {
        var doc = JSON.fromJson(json, JsonObject.class);
        require(doc != null && doc.keySet().equals(Set.of(fields)), "Expected fields " + List.of(fields));
        require(integer(doc.get("schema")) == 1, "Unsupported schema " + doc.get("schema"));
        return doc;
    }

    static String string(JsonElement value) {
        require(value.isJsonPrimitive() && value.getAsJsonPrimitive().isString(), "Expected string, got " + value);
        return value.getAsString();
    }

    static int integer(JsonElement value) {
        require(value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber(), "Expected integer, got " + value);
        return Integer.parseInt(value.getAsString());
    }

    static void require(boolean valid, String message) {
        if (!valid) throw new IllegalArgumentException(message);
    }
}
