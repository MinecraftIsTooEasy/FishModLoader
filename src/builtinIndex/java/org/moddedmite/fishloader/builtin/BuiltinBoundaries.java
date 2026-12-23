package org.moddedmite.fishloader.builtin;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.Remapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

/** Validate the assembled class graph without resolving or initializing any application class. */
final class BuiltinBoundaries {
    private record Owner(BuiltinModule module, boolean exported, Set<String> grants, ClassReader reader) {}

    private final Path shared;
    private final Path mixinApi;
    private final MixinOwnership mixins;
    private final Map<String, Path> parents = new HashMap<>();
    private final Map<String, Owner> classes = new HashMap<>();
    private final Map<String, Set<String>> members = new HashMap<>();
    private final Set<String> errors = new TreeSet<>();

    BuiltinBoundaries(Path shared, Path mixinApi, MixinOwnership mixins) {
        this.shared = shared;
        this.mixinApi = mixinApi;
        this.mixins = mixins;
    }

    void parent(Path root) throws IOException {
        if (!Files.isDirectory(root)) return;
        try (var files = Files.walk(root)) {
            for (var file : files.filter(p -> p.toString().endsWith(".class")).toList()) {
                String name = root.relativize(file).toString().replace('\\', '/');
                name = name.substring(0, name.length() - ".class".length()).replace('/', '.');
                if (parents.putIfAbsent(name, file) != null) throw new IOException("Duplicate loader class " + name);
            }
        }
    }

    void module(BuiltinModule mod, Path main, Path api, Set<String> grants) throws IOException {
        for (String grant : grants) {
            String name = grant.substring(0, grant.indexOf('#'));
            if (!members.containsKey(name) && parents.containsKey(name)) {
                members.put(name, declaredMembers(parents.get(name)));
            }
            if (!members.containsKey(name) || !(grant.endsWith("#-") || members.get(name).contains(grant))) {
                errors.add(mod.id() + ": stale grant " + grant + " (gradle/builtin-access.gradle)");
            }
        }
        collect(mod, main, false, grants);
        collect(mod, api, true, grants);
    }

    private void collect(BuiltinModule mod, Path root, boolean exported, Set<String> grants) throws IOException {
        if (!Files.isDirectory(root)) return;
        String prefix = mod.gamePackage().substring(0, mod.gamePackage().length() - "game.".length());
        try (var files = Files.walk(root)) {
            for (var file : files.filter(Files::isRegularFile).sorted().toList()) {
                if (!file.toString().endsWith(".class")) throw new IOException(mod.id() + " cannot bundle " + file);
                var reader = new ClassReader(Files.readAllBytes(file));
                String name = reader.getClassName().replace('/', '.');
                String location = mod.id() + "/builtin.json: " + name;
                boolean legacy = mod.legacyClasses().containsKey(name.split("[$]", 2)[0]);
                if (!file.equals(root.resolve(reader.getClassName() + ".class"))
                        || (!legacy && !name.startsWith(prefix)) || exported != name.startsWith(prefix + "api.")) {
                    errors.add(location + " in wrong package or source set: " + file);
                }
                var owner = new Owner(mod, exported, grants, reader);
                if (parents.containsKey(name) || classes.putIfAbsent(name, owner) != null) {
                    errors.add(location + " duplicate class");
                }
            }
        }
    }

    void verify() throws IOException {
        classes.forEach((name, owner) -> {
            // A full visitor is needed for code, annotations, generic signatures and bootstrap handles.
            var references = new References();
            owner.reader.accept(new ClassRemapper(new ClassWriter(0), references), 0);
            for (String target : references.types) {
                String reason = violation(owner, target);
                if (reason != null) errors.add(owner.module.id() + "/builtin.json: " + name + " -> " + target + ": " + reason);
            }
            for (String access : references.members) {
                String type = access.substring(0, access.indexOf('#'));
                // javac can name a subclass for inherited JDK methods, e.g. VideoOption.ordinal().
                if (members.containsKey(type) && members.get(type).contains(access) && !owner.grants.contains(access)) {
                    errors.add(owner.module.id() + "/builtin.json: " + name + " -> " + access + ": ungranted member");
                }
            }
        });
        if (!errors.isEmpty()) throw new IOException(String.join("\n", errors));
    }

    private boolean internal(String name) {
        String path = name.replace('.', '/') + ".class";
        return parents.containsKey(name) && !Files.isRegularFile(shared.resolve(path))
                && !Files.isRegularFile(mixinApi.resolve(path));
    }

    private String violation(Owner source, String name) {
        var target = classes.get(name);
        if (source.exported) {
            if (target != null && target.exported && source.module == target.module) return null;
            String path = name.replace('.', '/') + ".class";
            if (Files.isRegularFile(shared.resolve(path)) || ClassLoader.getPlatformClassLoader().getResource(path) != null) {
                return null;
            }
            return "API may reference only its own exports, shared API and JDK";
        }
        if (target == null) {
            if (internal(name) && source.grants.stream().noneMatch(g -> g.startsWith(name + "#"))) {
                return "ungranted Loader class";
            }
            if (!parents.containsKey(name) && name.startsWith("org.moddedmite.fishloader.builtin.")) {
                return "missing builtin class";
            }
            return null;
        }
        if (source.module == target.module) return null;
        if (mixins.isMixin(name)) return "cross-module Mixin";
        if (!target.exported) return "private implementation of " + target.module.id();
        if (!source.module.depends().containsKey(target.module.id())) return "missing direct dependency on " + target.module.id();
        return null;
    }

    private static String method(String name, String descriptor) {
        return name + Arrays.stream(Type.getArgumentTypes(descriptor))
                .map(Type::getClassName).collect(Collectors.joining(",", "(", ")"));
    }

    // Verify the grant still names a real declaration, including fields folded away by javac.
    private static Set<String> declaredMembers(Path file) throws IOException {
        var reader = new ClassReader(Files.readAllBytes(file));
        String prefix = reader.getClassName().replace('/', '.') + "#";
        var result = new HashSet<String>();
        reader.accept(new ClassVisitor(Opcodes.ASM9) {
            @Override public FieldVisitor visitField(int access, String name, String desc, String signature, Object value) {
                result.add(prefix + name);
                return null;
            }
            @Override public MethodVisitor visitMethod(int access, String name, String desc, String signature, String[] exceptions) {
                result.add(prefix + method(name, desc));
                return null;
            }
        }, ClassReader.SKIP_CODE);
        return result;
    }

    private static final class References extends Remapper {
        final Set<String> types = new HashSet<>();
        final Set<String> members = new HashSet<>();

        References() { super(Opcodes.ASM9); }

        @Override public String map(String name) {
            types.add(name.replace('/', '.'));
            return name;
        }

        @Override public String mapFieldName(String owner, String name, String descriptor) {
            members.add(owner.replace('/', '.') + "#" + name);
            return name;
        }

        @Override public String mapMethodName(String owner, String name, String descriptor) {
            members.add(owner.replace('/', '.') + "#" + method(name, descriptor));
            return name;
        }
    }
}
