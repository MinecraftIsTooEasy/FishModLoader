package org.moddedmite.fishloader.builtin;

import com.google.gson.Gson;
import net.xiaoyu233.fml.util.Constants;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Set;

/** Build-only entry point. Validate the exact paths that processResources will package. */
public final class GenerateBuiltinIndex {
    public static void main(String[] args) throws IOException {
        Path root = Path.of(args[0]);
        Path index = Path.of(args[1]);
        var modules = new ArrayList<String>();
        var mixins = new MixinOwnership();
        var boundaries = new BuiltinBoundaries(Path.of(args[2]), Path.of(args[3]), mixins);
        int moduleCountIndex = 5 + Integer.parseInt(args[4]);
        for (int i = 5; i < moduleCountIndex; i++) {
            Path classes = Path.of(args[i]);
            mixins.verify(Constants.MOD_ID, classes, root, List.of());
            boundaries.parent(classes);
        }
        int end = moduleCountIndex + 1 + Integer.parseInt(args[moduleCountIndex]);
        for (int i = moduleCountIndex + 1; i < end; i++) {
            Path dir = root.resolve(args[i]);
            try (var files = Files.list(dir)) {
                var declarations = files.filter(path -> path.toString().endsWith(".json")).toList();
                if (declarations.size() != 1) throw new IOException("Expected one declaration in " + dir);
                modules.add(args[i] + "/" + declarations.getFirst().getFileName());
            }
        }
        String json = new Gson().toJson(new Index(1, modules)) + "\n";
        var catalog = BuiltinCatalog.parse(json, root);
        new BuiltinSettings(catalog); // Build the same in-memory schema without touching player files.
        var outputs = new HashMap<String, Output>();
        for (int i = end; i < args.length; i += 5) {
            outputs.put(args[i], new Output(Path.of(args[i + 1]), Path.of(args[i + 2]), Path.of(args[i + 3]),
                    Set.of(args[i + 4].split(" "))));
        }
        var states = new HashMap<String, String>();
        for (var mod : catalog.modules()) {
            mod.metadata(); // Validate version predicates even on the other side.
            var output = outputs.remove(mod.id());
            if (output == null) throw new IOException("Missing project for " + mod.id() + "/builtin.json");
            output.verify(mod);
            mixins.verify(mod.id(), output.classes(), output.resources(), mod.mixins());
            mixins.verify(mod.id(), output.api(), output.resources(), List.of());
            boundaries.module(mod, output.classes(), output.api(), output.grants());
            states.put(mod.id(), "active");
        }
        if (!outputs.isEmpty()) throw new IOException("Missing declarations for " + outputs.keySet());
        BuiltinPlan.order(catalog.modules(), states);
        boundaries.verify();
        Files.createDirectories(index.getParent());
        Files.writeString(index, json);
    }

    private record Output(Path classes, Path api, Path resources, Set<String> grants) {
        void verify(BuiltinModule mod) throws IOException {
            for (String name : mod.legacyClasses().keySet()) {
                if (!Files.isRegularFile(classes.resolve(name.replace('.', '/') + ".class"))) {
                    throw new IOException(mod.id() + "/builtin.json: missing legacy class " + name);
                }
            }
            for (var group : mod.entrypoints().values()) {
                for (String name : group) {
                    if (!Files.isRegularFile(classes.resolve(name.replace('.', '/') + ".class"))) {
                        throw new IOException(mod.id() + "/builtin.json: missing entrypoint " + name);
                    }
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
