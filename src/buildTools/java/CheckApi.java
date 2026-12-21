import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.TreeSet;
import java.util.jar.JarFile;

import static org.objectweb.asm.Opcodes.*;

/** Compare published JVM descriptors without loading game types or depending on a particular javap format. */
public final class CheckApi {
    private static final int VISIBLE = ACC_PUBLIC | ACC_PROTECTED;

    public static void main(String[] args) throws IOException {
        var api = new TreeSet<String>();
        try (var jar = new JarFile(args[0])) {
            for (var entry : jar.stream().toList()) {
                String path = entry.getName();
                if (!path.endsWith(".class") || !included(path)) continue;
                ClassNode type = new ClassNode();
                try (var stream = jar.getInputStream(entry)) {
                    new ClassReader(stream).accept(type, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
                }
                recordApi(api, type);
            }
        }
        if (api.isEmpty()) throw new IOException("Empty FishLoader API");
        Path snapshot = Path.of(args[1]);
        Files.createDirectories(snapshot.getParent());
        Files.writeString(snapshot, String.join("\n", api) + "\n");
        if (args.length == 2) return;
        var baseline = Files.readAllLines(Path.of(args[2]));
        if (baseline.isEmpty()) throw new IOException("Empty API baseline");
        var removed = new TreeSet<>(baseline);
        removed.removeAll(api);
        if (!removed.isEmpty()) {
            removed.forEach(line -> System.err.println("Missing or changed: " + line));
            throw new AssertionError(removed.size() + " API differences. Review " + snapshot);
        }
        System.out.println("API baseline passed: " + baseline.size() + " declarations");
    }

    private static boolean included(String path) {
        return path.startsWith("net/fabricmc/api/") || path.startsWith("net/fabricmc/loader/api/")
                || (path.startsWith("net/xiaoyu233/fml/") && !path.startsWith("net/xiaoyu233/fml/reload/transform/"));
    }

    private static void recordApi(Set<String> api, ClassNode type) {
        int access = type.innerClasses.stream().filter(inner -> type.name.equals(inner.name))
                .map(inner -> inner.access).findFirst().orElse(type.access);
        if ((access & VISIBLE) == 0) return;
        String owner = type.name.replace('/', '.') + " ";
        api.add(owner + flags(access) + ((access & ACC_INTERFACE) != 0 ? "interface" : "class") + " " + type.superName);
        for (String parent : type.interfaces) api.add(owner + "implements " + parent);
        for (var field : type.fields) {
            if ((field.access & VISIBLE) != 0) api.add(owner + flags(field.access) + field.name + " " + field.desc);
        }
        for (var method : type.methods) {
            // Bridge methods also participate in linking already-compiled consumers.
            if ((method.access & VISIBLE) != 0) api.add(owner + flags(method.access) + method.name + method.desc);
        }
    }

    private static String flags(int access) {
        return ((access & ACC_PUBLIC) != 0 ? "public " : "protected ")
                + ((access & ACC_STATIC) != 0 ? "static " : "")
                + ((access & ACC_ABSTRACT) != 0 ? "abstract " : "")
                + ((access & ACC_FINAL) != 0 ? "final " : "");
    }
}
