package org.moddedmite.fishloader.builtin;

import com.google.gson.Gson;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

/** Build-only entry point. Validate the exact paths that processResources will package. */
public final class GenerateBuiltinIndex {
    public static void main(String[] args) throws IOException {
        Path root = Path.of(args[0]);
        Path index = Path.of(args[1]);
        var modules = new ArrayList<String>();
        int end = 3 + Integer.parseInt(args[2]);
        for (int i = 3; i < end; i++) {
            Path dir = root.resolve(args[i]);
            try (var files = Files.list(dir)) {
                var declarations = files.filter(path -> path.toString().endsWith(".json")).toList();
                if (declarations.size() != 1) throw new IOException("Expected one declaration in " + dir);
                modules.add(args[i] + "/" + declarations.getFirst().getFileName());
            }
        }
        String json = new Gson().toJson(new Index(1, modules)) + "\n";
        var catalog = BuiltinCatalog.parse(json, root);
        var outputs = new HashMap<String, Output>();
        for (int i = end; i < args.length; i += 3) {
            outputs.put(args[i], new Output(Path.of(args[i + 1]), Path.of(args[i + 2])));
        }
        var states = new HashMap<String, String>();
        for (var mod : catalog.modules()) {
            mod.metadata(); // Validate version predicates even on the other side.
            var output = outputs.remove(mod.id());
            if (output == null) throw new IOException("Missing project for " + mod.id() + "/builtin.json");
            output.verify(mod);
            states.put(mod.id(), "active");
        }
        if (!outputs.isEmpty()) throw new IOException("Missing declarations for " + outputs.keySet());
        BuiltinPlan.order(catalog.modules(), states);
        Files.createDirectories(index.getParent());
        Files.writeString(index, json);
    }

    private record Output(Path classes, Path resources) {
        // These public types predate the split. Keep their binary names, including nested UI classes.
        private boolean legacyClass(BuiltinModule mod, Path file) {
            String name = switch (mod.id()) {
                case "fish-video" -> "net/xiaoyu233/fml/video/VideoScreen";
                case "fish-terrain" -> "net/xiaoyu233/fml/terrain/TerrainBudget";
                default -> null;
            };
            String path = classes.relativize(file).toString().replace('\\', '/');
            return name != null && (path.equals(name + ".class") || path.startsWith(name + "$"));
        }

        void verify(BuiltinModule mod) throws IOException {
            Path owned = classes.resolve(mod.gamePackage().replace('.', '/')).getParent();
            if (Files.isDirectory(classes)) {
                try (var files = Files.walk(classes)) {
                    for (var file : files.filter(Files::isRegularFile).toList()) {
                        if (!file.toString().endsWith(".class") || (!file.startsWith(owned) && !legacyClass(mod, file))) {
                            throw new IOException(mod.id() + " cannot bundle " + file);
                        }
                    }
                }
            }
            for (var group : mod.entrypoints().values()) {
                for (String name : group) {
                    if (!Files.isRegularFile(classes.resolve(name.replace('.', '/') + ".class"))) {
                        throw new IOException(mod.id() + "/builtin.json: missing entrypoint " + name);
                    }
                }
            }
            for (String config : mod.mixins()) {
                if (!Files.isRegularFile(resources.resolve(config))) {
                    throw new IOException(mod.id() + "/builtin.json: missing Mixin config " + config);
                }
            }
            if (Files.isDirectory(resources)) {
                try (var files = Files.walk(resources)) {
                    for (var file : files.filter(Files::isRegularFile).toList()) {
                        if (!mod.mixins().contains(resources.relativize(file).toString())) {
                            throw new IOException(mod.id() + " cannot bundle undeclared resource " + file);
                        }
                    }
                }
            }
        }
    }

    private record Index(int schema, List<String> modules) {}
}
