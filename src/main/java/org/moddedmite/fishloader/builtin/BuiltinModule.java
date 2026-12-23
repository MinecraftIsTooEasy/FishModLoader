package org.moddedmite.fishloader.builtin;

import com.google.gson.JsonObject;
import net.fabricmc.loader.api.VersionParsingException;
import net.fabricmc.loader.api.metadata.ModDependency;
import net.fabricmc.loader.api.metadata.ModEnvironment;
import net.fabricmc.loader.impl.metadata.BuiltinModMetadata;
import net.fabricmc.loader.impl.metadata.ModDependencyImpl;
import net.xiaoyu233.fml.config.ValueCodec;
import net.xiaoyu233.fml.util.Constants;

import java.util.*;

import static org.moddedmite.fishloader.builtin.BuiltinCatalog.*;

/** Declarative only. No game or entrypoint classes are resolved while planning. */
record BuiltinModule(String id, boolean required, ModEnvironment environment, Set<Integer> releases,
                     Condition condition, Map<String, ClassOwner> legacyClasses, List<Setting> settings,
                     Map<String, String> depends, List<String> mixins, Map<String, List<String>> entrypoints) {
    private static final Set<String> FIELDS = Set.of("schema", "kind", "id", "required", "environment",
            "depends", "mixins", "entrypoints");

    record Setting(String owner, String key, boolean initial, String comment) {
        static Setting parse(String id, JsonObject doc) {
            require(doc.keySet().equals(Set.of("key", "default", "comment")), "Invalid setting fields " + doc.keySet());
            String key = string(doc.get("key"));
            try {
                return new Setting(id, key, ValueCodec.BOOLEAN.decode(doc.get("default")), string(doc.get("comment")));
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("Invalid setting " + key + ": " + e.getMessage(), e);
            }
        }
    }

    enum ClassOwner { PARENT, KNOT }
    enum Condition { ALWAYS, TERRAIN_BUDGET_REQUESTED, RAY_TRACING_REQUESTED }

    String gamePackage() {
        return "org.moddedmite.fishloader.builtin." + id.replaceFirst("^fish-", "").replace('-', '_') + ".game.";
    }

    static BuiltinModule parse(String id, JsonObject doc) {
        var fields = new HashSet<>(doc.keySet());
        fields.remove("miteReleases");
        fields.remove("condition");
        fields.remove("legacyClasses");
        fields.remove("settings");
        require(fields.equals(FIELDS), "Invalid builtin fields " + fields);
        require(integer(doc.get("schema")) == 1, "Unsupported schema");
        require(id.equals(string(doc.get("id"))) && "mod".equals(string(doc.get("kind"))), "Expected mod " + id);
        require(doc.getAsJsonPrimitive("required").isBoolean(), "required must be boolean");
        var environment = switch (string(doc.get("environment"))) {
            case "*" -> ModEnvironment.UNIVERSAL;
            case "client" -> ModEnvironment.CLIENT;
            case "server" -> ModEnvironment.SERVER;
            default -> throw new IllegalArgumentException("Invalid environment " + doc.get("environment"));
        };
        Condition condition = Condition.ALWAYS;
        if (doc.has("condition")) {
            require(environment == ModEnvironment.CLIENT, "Invalid client condition " + doc.get("condition"));
            condition = switch (string(doc.get("condition"))) {
                case "terrainBudgetRequested" -> Condition.TERRAIN_BUDGET_REQUESTED;
                case "rayTracingRequested" -> Condition.RAY_TRACING_REQUESTED;
                default -> throw new IllegalArgumentException("Invalid client condition " + doc.get("condition"));
            };
        }
        var releases = new HashSet<Integer>();
        if (doc.has("miteReleases")) {
            for (var value : doc.getAsJsonArray("miteReleases")) {
                int release = integer(value);
                require(release > 0 && releases.add(release), "Invalid or duplicate MITE release " + release);
            }
            require(!releases.isEmpty(), "Empty miteReleases");
        }
        var dependencies = new TreeMap<String, String>();
        doc.getAsJsonObject("depends").entrySet().forEach(entry -> {
            String range = string(entry.getValue());
            require(!range.isBlank(), "Empty version for " + entry.getKey());
            dependencies.put(entry.getKey(), range);
        });
        var legacyClasses = new TreeMap<String, ClassOwner>();
        if (doc.has("legacyClasses")) {
            doc.getAsJsonObject("legacyClasses").entrySet().forEach(entry -> {
                String name = entry.getKey();
                require(name.matches("net[.]xiaoyu233[.]fml[.]([a-zA-Z_][a-zA-Z0-9_]*[.])*[A-Z][a-zA-Z0-9_]*"),
                        "Invalid legacy class " + name);
                legacyClasses.put(name, switch (string(entry.getValue())) {
                    case "parent" -> ClassOwner.PARENT;
                    case "knot" -> ClassOwner.KNOT;
                    default -> throw new IllegalArgumentException("Invalid class loader for " + name);
                });
            });
        }
        var settings = new ArrayList<Setting>();
        if (doc.has("settings")) {
            for (var value : doc.getAsJsonArray("settings")) settings.add(Setting.parse(id, value.getAsJsonObject()));
        }
        var configs = new ArrayList<String>();
        for (var element : doc.getAsJsonArray("mixins")) {
            String name = string(element);
            require(name.matches("[a-zA-Z0-9_-][a-zA-Z0-9_.-]*[.]json"), "Invalid Mixin config " + name);
            configs.add(name);
        }
        var entries = new LinkedHashMap<String, List<String>>();
        for (var entry : doc.getAsJsonObject("entrypoints").entrySet()) {
            require(!entry.getKey().isBlank(), "Empty entrypoint key");
            var classes = new LinkedHashSet<String>();
            for (var value : entry.getValue().getAsJsonArray()) {
                String name = string(value);
                require(name.matches("[a-zA-Z_$][a-zA-Z0-9_$]*([.][a-zA-Z_$][a-zA-Z0-9_$]*)+")
                        && classes.add(name), "Invalid or duplicate entrypoint " + name);
            }
            entries.put(entry.getKey(), List.copyOf(classes));
        }
        var module = new BuiltinModule(id, doc.get("required").getAsBoolean(), environment, Set.copyOf(releases), condition,
                Collections.unmodifiableMap(legacyClasses), List.copyOf(settings), Collections.unmodifiableMap(dependencies),
                List.copyOf(configs), Collections.unmodifiableMap(entries));
        entries.values().forEach(names -> names.forEach(name ->
                require(name.startsWith(module.gamePackage()), "Entrypoint outside " + module.gamePackage() + ": " + name)));
        return module;
    }

    BuiltinModMetadata metadata() {
        var builder = new BuiltinModMetadata.Builder(id, Constants.VERSION).setEnvironment(environment);
        depends.forEach((target, range) -> {
            try {
                builder.addDependency(new ModDependencyImpl(ModDependency.Kind.DEPENDS, target, List.of(range)));
            } catch (VersionParsingException e) {
                throw new IllegalArgumentException(id + "/builtin.json: invalid dependency " + target + " " + range, e);
            }
        });
        mixins.forEach(builder::addMixinConfig);
        entrypoints.forEach((key, values) -> values.forEach(value -> builder.addEntrypoint(key, value)));
        return builder.build();
    }
}
