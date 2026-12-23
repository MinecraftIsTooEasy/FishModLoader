package org.moddedmite.fishloader.builtin;

import com.google.gson.JsonParser;

import java.io.IOException;
import java.lang.classfile.Attributes;
import java.lang.classfile.ClassFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/** Match each module's declarations to its own compiled classes without loading game types. */
final class MixinOwnership {
    private final Map<String, String> owners = new HashMap<>();

    boolean isMixin(String name) {
        return owners.containsKey(name);
    }

    void verify(String id, Path classes, Path resources, List<String> configs) throws IOException {
        var unclaimed = new TreeSet<String>();
        if (Files.isDirectory(classes)) {
            try (var files = Files.walk(classes)) {
                for (var file : files.filter(path -> path.toString().endsWith(".class")).toList()) {
                    var model = ClassFile.of().parse(file);
                    var annotations = model.findAttribute(Attributes.runtimeInvisibleAnnotations());
                    if (annotations.isPresent() && annotations.get().annotations().stream()
                            .anyMatch(a -> a.className().equalsString("Lorg/spongepowered/asm/mixin/Mixin;"))) {
                        unclaimed.add(model.thisClass().asInternalName().replace('/', '.'));
                    }
                }
            }
        }
        for (String config : configs) {
            Path path = resources.resolve(config);
            if (!Files.isRegularFile(path)) throw new IOException(id + ": missing Mixin config " + config);
            var doc = JsonParser.parseString(Files.readString(path)).getAsJsonObject();
            String prefix = doc.get("package").getAsString() + ".";
            for (String group : List.of("mixins", "client", "server")) {
                if (!doc.has(group)) continue;
                for (var value : doc.getAsJsonArray(group)) {
                    String name = prefix + value.getAsString();
                    String previous = owners.putIfAbsent(name, config);
                    if (previous != null) throw new IOException("Duplicate Mixin " + name + " in " + previous + " and " + config);
                    if (!unclaimed.remove(name)) throw new IOException(config + ": no @Mixin " + name + " compiled by " + id);
                }
            }
        }
        if (!unclaimed.isEmpty()) throw new IOException(id + ": undeclared Mixins " + unclaimed);
    }
}
