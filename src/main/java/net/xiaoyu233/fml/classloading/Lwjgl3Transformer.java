package net.xiaoyu233.fml.classloading;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.Remapper;

import static org.objectweb.asm.Opcodes.ASM9;
import static org.objectweb.asm.Opcodes.DUP;
import static org.objectweb.asm.Opcodes.GETFIELD;
import static org.objectweb.asm.Opcodes.ICONST_0;
import static org.objectweb.asm.Opcodes.INVOKESPECIAL;
import static org.objectweb.asm.Opcodes.INVOKESTATIC;
import static org.objectweb.asm.Opcodes.POP;
import static org.objectweb.asm.Opcodes.POP2;
import static org.objectweb.asm.Opcodes.PUTFIELD;

/** Adapt R196 and Paulscode only. Unchanged GL/AL calls go directly to LWJGL 3. */
public final class Lwjgl3Transformer {
    private static final String DISPLAY = "org/lwjglx/opengl/Display";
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
            public MethodVisitor visitMethod(int access, String method, String descriptor, String signature, String[] exceptions) {
                var visitor = super.visitMethod(access, method, descriptor, signature, exceptions);
                return new MethodVisitor(ASM9, visitor) {
                    // The first skybox viewport feeds a fixed 256x256 texture. The second restores the window.
                    private boolean panorama = className.equals("net/minecraft/GuiMainMenu") && method.equals("renderSkybox");

                    @Override
                    public void visitFieldInsn(int opcode, String owner, String name, String desc) {
                        // R196's two exclusive-mode checks exit on focus loss and skip resize events.
                        // SDL desktop fullscreen is still a window and can differ from the desktop size.
                        if (opcode == GETFIELD && method.equals("runGameLoop") && owner.equals("net/minecraft/Minecraft")
                                && name.equals("fullscreen") && desc.equals("Z")) {
                            super.visitInsn(POP);
                            super.visitInsn(ICONST_0);
                            return;
                        }
                        super.visitFieldInsn(opcode, owner, name, desc);
                    }

                    @Override
                    public void visitMethodInsn(int opcode, String owner, String name, String desc, boolean itf) {
                        if (opcode == INVOKESPECIAL && method.equals("toggleFullscreen")
                                && owner.equals("net/minecraft/Minecraft") && name.equals("updateDisplayMode") && desc.equals("()V")) {
                            // R196 otherwise restores the launch size even after the user resized the window.
                            rememberSize(owner, "Width");
                            rememberSize(owner, "Height");
                        }
                        if (opcode == INVOKESTATIC && owner.equals("net/minecraft/ScreenShotHelper")
                                && name.equals("saveScreenshot") && desc.equals("(Ljava/io/File;II)Ljava/lang/String;")) {
                            // Replace both dimensions before R196 allocates its glReadPixels buffer.
                            super.visitInsn(POP2);
                            super.visitMethodInsn(INVOKESTATIC, DISPLAY, "getFramebufferWidth", "()I", false);
                            super.visitMethodInsn(INVOKESTATIC, DISPLAY, "getFramebufferHeight", "()I", false);
                        }
                        // AWT clipboard access is incompatible with macOS first-thread SDL.
                        if (opcode == INVOKESTATIC && (owner.equals("net/minecraft/GuiScreen")
                                || owner.equals("net/minecraft/GuiConfirmOpenLink"))
                                && ((name.equals("getClipboardString") && desc.equals("()Ljava/lang/String;"))
                                || (name.equals("setClipboardString") && desc.equals("(Ljava/lang/String;)V")))) {
                            owner = "org/lwjglx/Sys";
                        } else if (opcode == INVOKESTATIC && owner.startsWith("org/lwjgl/")) {
                            switch (owner + "." + name + desc) {
                                case "org/lwjgl/opengl/GL11.glViewport(IIII)V" -> {
                                    if (panorama) panorama = false;
                                    else owner = "org/lwjglx/opengl/GL11Compat";
                                }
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

                    private void rememberSize(String owner, String axis) {
                        super.visitInsn(DUP);
                        super.visitMethodInsn(INVOKESTATIC, DISPLAY, "get" + axis, "()I", false);
                        super.visitFieldInsn(PUTFIELD, owner, "tempDisplay" + axis, "I");
                    }
                };
            }
        }, 0);
        return writer.toByteArray();
    }
}
