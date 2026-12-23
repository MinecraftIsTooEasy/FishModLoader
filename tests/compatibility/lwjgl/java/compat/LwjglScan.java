package compat;

import net.xiaoyu233.fml.classloading.Lwjgl3Transformer;
import org.objectweb.asm.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.jar.JarFile;

/** Check static bytecode references without initializing mod classes or loading native libraries. */
public final class LwjglScan {
    private static final Map<String, Set<String>> cache = new HashMap<>();

    private static Set<String> members(String owner) {
        if (cache.containsKey(owner)) return cache.get(owner);
        Set<String> result = new HashSet<>();
        cache.put(owner, result);
        try (var stream = LwjglScan.class.getResourceAsStream("/" + owner + ".class")) {
            if (stream == null) return result;
            var reader = new ClassReader(stream);
            if (reader.getSuperName() != null) result.addAll(members(reader.getSuperName()));
            reader.accept(new ClassVisitor(Opcodes.ASM9) {
                public MethodVisitor visitMethod(int flags, String name, String desc, String sig, String[] errors) {
                    if ((flags & Opcodes.ACC_PUBLIC) != 0) result.add(name + desc);
                    return null;
                }
                public FieldVisitor visitField(int flags, String name, String desc, String sig, Object value) {
                    if ((flags & Opcodes.ACC_PUBLIC) != 0) result.add(name + desc);
                    return null;
                }
            }, ClassReader.SKIP_CODE);
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        return result;
    }

    public static void main(String[] args) throws IOException {
        int missing = 0;
        try (var paths = Files.list(Path.of(args[0]))) {
            for (var file : paths.filter(p -> p.toString().endsWith(".jar")).sorted().toList()) {
                Set<String> calls = new TreeSet<>();
                try (var jar = new JarFile(file.toFile())) {
                    for (var entry : jar.stream().filter(e -> e.getName().endsWith(".class")).toList()) {
                        try (var in = jar.getInputStream(entry)) {
                            byte[] input = in.readAllBytes();
                            byte[] output = Lwjgl3Transformer.transform(input);
                            if (output == input) continue;
                            new ClassReader(output).accept(new ClassVisitor(Opcodes.ASM9) {
                                public MethodVisitor visitMethod(int flags, String method, String descriptor, String sig, String[] errors) {
                                    return new MethodVisitor(Opcodes.ASM9) {
                                        void check(String owner, String name, String desc) {
                                            if (!owner.startsWith("org/lwjgl/") && !owner.startsWith("org/lwjglx/")) return;
                                            boolean found = members(owner).contains(name + desc);
                                            calls.add((found ? "[OK] " : "[MISSING] ") + owner + "." + name + desc);
                                        }
                                        public void visitMethodInsn(int op, String owner, String name, String desc, boolean itf) {
                                            check(owner, name, desc);
                                        }
                                        public void visitFieldInsn(int op, String owner, String name, String desc) {
                                            check(owner, name, desc);
                                        }
                                    };
                                }
                            }, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
                        }
                    }
                }
                System.out.println(file.getFileName() + " (" + calls.size() + ")");
                calls.forEach(System.out::println);
                missing += (int) calls.stream().filter(c -> c.startsWith("[MISSING]")).count();
            }
        }
        if (missing > 0) throw new IllegalStateException(missing + " unresolved LWJGL references");
    }
}
