package net.xiaoyu233.fml.util;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.Opcodes;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.jar.JarFile;

/** Read the release without initializing Minecraft or requiring the mapped game on the classpath. */
public final class MITEReleaseReader {
    private MITEReleaseReader() {}

    public static String fromJar(Path source) throws IOException {
        try (var jar = new JarFile(source.toFile())) {
            // Minecraft 1.6.4 uses the official name atv before remapping.
            var entry = jar.getJarEntry("atv.class");
            if (entry == null) entry = jar.getJarEntry("net/minecraft/Minecraft.class");
            if (entry == null) entry = jar.getJarEntry("net/minecraft/client/MinecraftClient.class");
            if (entry == null) return "unknown";
            try (var input = jar.getInputStream(entry)) {
                int release = read(input);
                return release > 0 ? Integer.toString(release) : "unknown";
            }
        }
    }

    static int read(InputStream input) throws IOException {
        var visitor = new ClassVisitor(Opcodes.ASM9) {
            int release;

            @Override
            public FieldVisitor visitField(int access, String name, String descriptor, String signature, Object value) {
                if ("MITE_release_number".equals(name) && value instanceof Integer number) release = number;
                return null;
            }
        };
        new ClassReader(input).accept(visitor, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return visitor.release;
    }
}
