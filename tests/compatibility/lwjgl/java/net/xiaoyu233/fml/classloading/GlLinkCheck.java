package net.xiaoyu233.fml.classloading;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.jar.JarFile;

/** Read the old ABI as data, and resolve the selected overloads on the LWJGL 3 classpath. */
public final class GlLinkCheck {
    public static void main(String[] args) throws Exception {
        var loader = GlLinkCheck.class.getClassLoader();
        int[] count = {0};
        try (var jar = new JarFile(args[0])) {
            for (int version : new int[]{11, 12, 13, 14, 15, 20, 21, 30, 31, 32}) {
                String owner = "org/lwjgl/opengl/GL" + version;
                Class<?> target = Class.forName(owner.replace('/', '.'), false, loader);
                try (var in = jar.getInputStream(jar.getJarEntry(owner + ".class"))) {
                    new ClassReader(in).accept(new ClassVisitor(Opcodes.ASM9) {
                        @Override
                        public MethodVisitor visitMethod(int flags, String name, String desc, String sig, String[] errors) {
                            String mapped = LegacyGlMethods.map(owner, name, desc);
                            if (name.equals(mapped)) return null;
                            try {
                                MethodHandles.publicLookup().findStatic(target, mapped,
                                        MethodType.fromMethodDescriptorString(desc, loader));
                                count[0]++;
                            } catch (ReflectiveOperationException e) {
                                throw new AssertionError(owner + "." + mapped + desc, e);
                            }
                            return null;
                        }
                    }, ClassReader.SKIP_CODE);
                }
            }
        }
        if (count[0] != 113) throw new AssertionError("Unexpected GL mapping count " + count[0]);
        System.out.println("Verified " + count[0] + " renamed GL bindings");
    }
}
