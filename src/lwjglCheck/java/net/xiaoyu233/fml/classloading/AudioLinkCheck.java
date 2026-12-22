package net.xiaoyu233.fml.classloading;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.jar.JarFile;

import static org.objectweb.asm.Opcodes.*;

/** Transform call sites for all public static playback methods, without loading LWJGL 2. */
public final class AudioLinkCheck {
    public static void main(String[] args) throws Exception {
        var loader = AudioLinkCheck.class.getClassLoader();
        var writer = new ClassWriter(0);
        writer.visit(V1_8, ACC_PUBLIC, "compat/AudioReferences", null, "java/lang/Object", null);
        int[] counts = {0, 0};
        try (var jar = new JarFile(args[0])) {
            for (String api : new String[]{"AL", "AL10", "AL11", "ALC10"}) {
                String owner = "org/lwjgl/openal/" + api;
                try (var in = jar.getInputStream(jar.getJarEntry(owner + ".class"))) {
                    new ClassReader(in).accept(new ClassVisitor(ASM9) {
                        @Override
                        public MethodVisitor visitMethod(int flags, String name, String desc, String sig, String[] errors) {
                            if ((flags & (ACC_PUBLIC | ACC_STATIC)) != (ACC_PUBLIC | ACC_STATIC)) return null;
                            var method = writer.visitMethod(ACC_PUBLIC | ACC_STATIC, "probe" + counts[0]++, desc, null, null);
                            method.visitCode();
                            int slot = 0;
                            for (var arg : org.objectweb.asm.Type.getArgumentTypes(desc)) {
                                method.visitVarInsn(arg.getOpcode(ILOAD), slot);
                                slot += arg.getSize();
                            }
                            method.visitMethodInsn(INVOKESTATIC, owner, name, desc, false);
                            method.visitInsn(org.objectweb.asm.Type.getReturnType(desc).getOpcode(IRETURN));
                            method.visitMaxs(Math.max(2, slot), slot);
                            method.visitEnd();
                            return null;
                        }
                    }, ClassReader.SKIP_CODE);
                }
            }
        }
        writer.visitEnd();
        new ClassReader(Lwjgl3Transformer.transform(writer.toByteArray())).accept(new ClassVisitor(ASM9) {
            @Override
            public MethodVisitor visitMethod(int flags, String method, String descriptor, String signature, String[] errors) {
                return new MethodVisitor(ASM9) {
                    @Override
                    public void visitMethodInsn(int op, String owner, String name, String desc, boolean itf) {
                        try {
                            var target = Class.forName(owner.replace('/', '.'), false, loader);
                            MethodHandles.publicLookup().findStatic(target, name, MethodType.fromMethodDescriptorString(desc, loader));
                            counts[1]++;
                        } catch (ReflectiveOperationException e) {
                            throw new AssertionError(owner + "." + name + desc, e);
                        }
                    }
                };
            }
        }, 0);
        if (counts[0] == 0 || counts[0] != counts[1]) throw new AssertionError("Incomplete audio scan");
        System.out.println("Verified " + counts[1] + " legacy OpenAL playback bindings");
    }
}
