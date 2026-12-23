package org.moddedmite.fishloader.builtin;

import com.google.gson.Gson;
import net.xiaoyu233.fml.util.Constants;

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
        var mixins = new MixinOwnership();
        mixins.verify(Constants.MOD_ID, Path.of(args[2]), Path.of(args[3]), List.of(Constants.LOADER_MIXINS));
        int end = 5 + Integer.parseInt(args[4]);
        for (int i = 5; i < end; i++) {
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
            mixins.verify(mod.id(), output.classes(), output.resources(), mod.mixins());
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
            String path = classes.relativize(file).toString().replace('\\', '/');
            return switch (mod.id()) {
                case "fish-video" -> matches(path, "video/VideoScreen");
                case "fish-terrain" -> matches(path, "terrain/TerrainBudget");
                case "fish-config-ui" -> matches(path, "config/editor/ConfigEditor");
                case "fish-resource" -> matches(path, "reload/utils/ModResourcePack") || matches(path, "reload/utils/LanguageLoader");
                case "fish-skin" -> matches(path, "reload/utils/SkinDownloadThread") ||
                        matches(path, "reload/utils/MojangAPI") ||
                        matches(path, "reload/transform/fix/skin/ThreadDownloadImageDataAccessor");
                case "fish-handshake" -> matches(path, "network/FMLClientProtocol") ||
                        matches(path, "network/LoginModCheck") ||
                        matches(path, "reload/utils/LoginPayload");
                case "fish-id-extend" -> matches(path, "reload/utils/MultiBlockChanges") ||
                        matches(path, "reload/utils/IdUtil") ||
                        matches(path, "reload/utils/id/IdAllocator") ||
                        matches(path, "reload/utils/id/IdRangeAllocator") ||
                        matches(path, "reload/utils/id/IdStorage") ||
                        matches(path, "reload/utils/id/IdType") ||
                        matches(path, "reload/utils/id/ModRange");
                default -> false;
            };
        }

        private boolean matches(String path, String type) {
            String name = "net/xiaoyu233/fml/" + type;
            return path.equals(name + ".class") || path.startsWith(name + "$");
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
