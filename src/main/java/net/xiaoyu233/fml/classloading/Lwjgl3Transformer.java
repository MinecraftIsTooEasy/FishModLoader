package net.xiaoyu233.fml.classloading;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.Remapper;

import static org.objectweb.asm.Opcodes.ASM9;
import static org.objectweb.asm.Opcodes.INVOKESTATIC;

/** Adapt R196 and Paulscode only. Unchanged GL/AL calls go directly to LWJGL 3. */
public final class Lwjgl3Transformer {
    private static final Remapper TYPES = new Remapper(ASM9) {
        @Override
        public String map(String type) {
            return switch (type) {
                case "org/lwjgl/util/glu/Project" -> "org/lwjglx/util/glu/GLU";
                case "org/lwjgl/opengl/GLContext" -> "org/lwjgl/opengl/GL";
                case "org/lwjgl/opengl/ContextCapabilities" -> "org/lwjgl/opengl/GLCapabilities";
                case "org/lwjgl/Sys", "org/lwjgl/LWJGLException",
                     "org/lwjgl/input/Keyboard", "org/lwjgl/input/Mouse",
                     "org/lwjgl/opengl/Display", "org/lwjgl/opengl/DisplayMode", "org/lwjgl/opengl/PixelFormat",
                     "org/lwjgl/openal/AL", "org/lwjgl/util/glu/GLU" ->
                        type.replace("org/lwjgl/", "org/lwjglx/");
                default -> type;
            };
        }
    };

    private Lwjgl3Transformer() {}

    public static byte[] transform(byte[] bytes) {
        ClassReader reader = new ClassReader(bytes);
        // Inspect class constants after Mixin, including references added by injections.
        char[] buffer = new char[reader.getMaxStringLength()];
        for (int i = 1; i < reader.getItemCount(); i++) {
            int offset = reader.getItem(i);
            if (offset != 0 && reader.readByte(offset - 1) == 7
                    && reader.readUTF8(offset, buffer).startsWith("org/lwjgl/")) {
                return rewrite(reader);
            }
        }
        return bytes;
    }

    private static byte[] rewrite(ClassReader reader) {
        ClassWriter writer = new ClassWriter(reader, 0);
        reader.accept(new ClassRemapper(writer, TYPES) {
            @Override
            protected MethodVisitor createMethodRemapper(MethodVisitor visitor) {
                return new MethodVisitor(ASM9, super.createMethodRemapper(visitor)) {
                    @Override
                    public void visitMethodInsn(int opcode, String owner, String name, String desc, boolean itf) {
                        // AWT clipboard access is incompatible with macOS first-thread SDL.
                        if (opcode == INVOKESTATIC && (owner.equals("net/minecraft/GuiScreen")
                                || owner.equals("net/minecraft/GuiConfirmOpenLink"))
                                && ((name.equals("getClipboardString") && desc.equals("()Ljava/lang/String;"))
                                || (name.equals("setClipboardString") && desc.equals("(Ljava/lang/String;)V")))) {
                            owner = "org/lwjglx/Sys";
                        } else if (opcode == INVOKESTATIC && owner.startsWith("org/lwjgl/")) {
                            switch (owner + "." + name + desc) {
                                case "org/lwjgl/opengl/GL11.glFog(ILjava/nio/FloatBuffer;)V",
                                     "org/lwjgl/opengl/GL11.glLight(IILjava/nio/FloatBuffer;)V",
                                     "org/lwjgl/opengl/GL11.glLightModel(ILjava/nio/FloatBuffer;)V",
                                     "org/lwjgl/opengl/GL11.glTexGen(IILjava/nio/FloatBuffer;)V",
                                     "org/lwjgl/openal/AL10.alListener(ILjava/nio/FloatBuffer;)V",
                                     "org/lwjgl/openal/AL10.alSource(IILjava/nio/FloatBuffer;)V" -> name += "fv";
                                case "org/lwjgl/opengl/GL11.glGetFloat(ILjava/nio/FloatBuffer;)V",
                                     "org/lwjgl/opengl/GL11.glGetInteger(ILjava/nio/IntBuffer;)V",
                                     "org/lwjgl/openal/AL10.alSourceStop(Ljava/nio/IntBuffer;)V" -> name += "v";
                                case "org/lwjgl/opengl/ARBOcclusionQuery.glGetQueryObjectuARB(IILjava/nio/IntBuffer;)V" ->
                                        name = "glGetQueryObjectuivARB";
                                case "org/lwjgl/opengl/GL11.glColorPointer(IZILjava/nio/ByteBuffer;)V",
                                     "org/lwjgl/opengl/GL11.glNormalPointer(ILjava/nio/ByteBuffer;)V",
                                     "org/lwjgl/opengl/GL11.glTexCoordPointer(IILjava/nio/FloatBuffer;)V",
                                     "org/lwjgl/opengl/GL11.glTexCoordPointer(IILjava/nio/ShortBuffer;)V",
                                     "org/lwjgl/opengl/GL11.glVertexPointer(IILjava/nio/FloatBuffer;)V" ->
                                        owner = "org/lwjglx/opengl/GL11Compat";
                            }
                        }
                        super.visitMethodInsn(opcode, owner, name, desc, itf);
                    }
                };
            }
        }, 0);
        return writer.toByteArray();
    }
}
