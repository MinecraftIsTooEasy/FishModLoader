package net.xiaoyu233.fml.classloading;

import net.fabricmc.loader.api.MappingResolver;
import net.xiaoyu233.fml.FishLoader;
import net.xiaoyu233.fml.mapping.RuntimeNamespace;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Type;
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

/** Adapt game and mod references after Mixin. Unchanged GL/AL calls go directly to LWJGL 3. */
public final class Lwjgl3Transformer {
    private static final String DISPLAY = "org/lwjglx/opengl/Display";
    private static final MappingResolver MAPPINGS = RuntimeNamespace.current() == RuntimeNamespace.NAMED
            ? FishLoader.getMappingResolver() : null;
    private static final String CLIENT = type("Minecraft");
    static final String CLIENT_CLASS = CLIENT.replace('/', '.');
    private static final String GL_HELPER = type("OpenGlHelper");
    private static final String MENU = type("GuiMainMenu");
    private static final String SCREEN = type("GuiScreen");
    private static final String CONFIRM = type("GuiConfirmOpenLink");
    private static final String SCREENSHOT = type("ScreenShotHelper");
    private static final String SKYBOX = method("GuiMainMenu", "renderSkybox", "(IIF)V");
    private static final String GAME_LOOP = method("Minecraft", "runGameLoop", "()V");
    private static final String FULLSCREEN = field("fullscreen", "Z");
    private static final String TOGGLE = method("Minecraft", "toggleFullscreen", "()V");
    private static final String UPDATE = method("Minecraft", "updateDisplayMode", "()V");
    private static final String SAVE = method("ScreenShotHelper", "saveScreenshot", "(Ljava/io/File;II)Ljava/lang/String;");
    private static final String GET_CLIPBOARD = method("GuiScreen", "getClipboardString", "()Ljava/lang/String;");
    private static final String SET_CLIPBOARD = method("GuiScreen", "setClipboardString", "(Ljava/lang/String;)V");

    private static String type(String name) {
        String mcp = "net.minecraft." + name;
        return (MAPPINGS == null ? mcp : MAPPINGS.mapClassName("intermediary", mcp)).replace('.', '/');
    }

    private static String method(String owner, String name, String desc) {
        return MAPPINGS == null ? name : MAPPINGS.mapMethodName("intermediary", "net.minecraft." + owner, name, desc);
    }

    private static String field(String name, String desc) {
        return MAPPINGS == null ? name : MAPPINGS.mapFieldName("intermediary", "net.minecraft.Minecraft", name, desc);
    }

    private static final Remapper TYPES = new Remapper(ASM9) {
        @Override
        public String map(String type) {
            return switch (type) {
                case "org/lwjgl/util/glu/Project" -> "org/lwjglx/util/glu/GLU";
                case "org/lwjgl/opengl/GLContext" -> "org/lwjgl/opengl/GL";
                case "org/lwjgl/opengl/ContextCapabilities" -> "org/lwjgl/opengl/GLCapabilities";
                case "org/lwjgl/util/vector/Quaternion", "org/lwjgl/Sys", "org/lwjgl/LWJGLException",
                     "org/lwjgl/input/Keyboard", "org/lwjgl/input/Mouse",
                     "org/lwjgl/opengl/Display", "org/lwjgl/opengl/DisplayMode", "org/lwjgl/opengl/PixelFormat",
                     "org/lwjgl/openal/AL", "org/lwjgl/util/glu/GLU" ->
                        type.replace("org/lwjgl/", "org/lwjglx/");
                default -> type;
            };
        }
    };

    private Lwjgl3Transformer() {}

    // MITE 196's dedicated server reads static fields on Minecraft before the first tick.
    // The verifier resolves the exception handler in its unused display setup method,
    // and the static initializer creates two display sizes. Neither needs a graphics API.
    public record DisplaySize(int width, int height) {}

    static byte[] transformServerClientClass(byte[] bytes) {
        ClassReader reader = new ClassReader(bytes);
        ClassWriter writer = new ClassWriter(reader, 0);
        reader.accept(new ClassRemapper(writer, new Remapper(ASM9) {
            @Override
            public String map(String type) {
                return switch (type) {
                    case "org/lwjgl/LWJGLException" -> "java/lang/Exception";
                    case "org/lwjgl/opengl/DisplayMode" -> Type.getInternalName(DisplaySize.class);
                    default -> type;
                };
            }
        }), 0);
        return writer.toByteArray();
    }

    public static byte[] transform(byte[] bytes) {
        // A descriptor may mention an old type without a CONSTANT_Class entry.
        // Search UTF-8 bytes before allocating ASM visitors for unrelated mod classes.
        outer: for (int i = 0; i <= bytes.length - LWJGL.length; i++) {
            if (bytes[i] != LWJGL[0]) continue;
            for (int j = 1; j < LWJGL.length; j++) {
                if (bytes[i + j] != LWJGL[j]) continue outer;
            }
            return rewrite(new ClassReader(bytes));
        }
        return bytes;
    }

    private static final byte[] LWJGL = "org/lwjgl/".getBytes(java.nio.charset.StandardCharsets.US_ASCII);

    private static byte[] rewrite(ClassReader reader) {
        boolean game = reader.getClassName().startsWith("net/minecraft/") || reader.getClassName().equals(GL_HELPER);
        ClassWriter writer = new ClassWriter(reader, 0);
        reader.accept(new ClassRemapper(writer, TYPES) {
            @Override
            public MethodVisitor visitMethod(int access, String method, String descriptor, String signature, String[] exceptions) {
                var visitor = super.visitMethod(access, method, descriptor, signature, exceptions);
                return new MethodVisitor(ASM9, visitor) {
                    // The first skybox viewport feeds a fixed 256x256 texture. The second restores the window.
                    private boolean panorama = className.equals(MENU) && method.equals(SKYBOX);

                    @Override
                    public void visitFieldInsn(int opcode, String owner, String name, String desc) {
                        // MITE 196's two exclusive-mode checks exit on focus loss and skip resize events.
                        // SDL desktop fullscreen is still a window and can differ from the desktop size.
                        if (game && opcode == GETFIELD && method.equals(GAME_LOOP) && owner.equals(CLIENT)
                                && name.equals(FULLSCREEN) && desc.equals("Z")) {
                            super.visitInsn(POP);
                            super.visitInsn(ICONST_0);
                            return;
                        }
                        super.visitFieldInsn(opcode, owner, name, desc);
                    }

                    @Override
                    public void visitMethodInsn(int opcode, String owner, String name, String desc, boolean itf) {
                        if (game && opcode == INVOKESPECIAL && method.equals(TOGGLE)
                                && owner.equals(CLIENT) && name.equals(UPDATE) && desc.equals("()V")) {
                            // MITE 196 otherwise restores the launch size even after the user resized the window.
                            rememberSize(owner, "Width");
                            rememberSize(owner, "Height");
                        }
                        if (game && opcode == INVOKESTATIC && owner.equals(SCREENSHOT)
                                && name.equals(SAVE) && desc.equals("(Ljava/io/File;II)Ljava/lang/String;")) {
                            // Replace both dimensions before MITE 196 allocates its glReadPixels buffer.
                            super.visitInsn(POP2);
                            super.visitMethodInsn(INVOKESTATIC, DISPLAY, "getFramebufferWidth", "()I", false);
                            super.visitMethodInsn(INVOKESTATIC, DISPLAY, "getFramebufferHeight", "()I", false);
                        }
                        // AWT clipboard access is incompatible with macOS first-thread SDL.
                        if (game && opcode == INVOKESTATIC && (owner.equals(SCREEN) || owner.equals(CONFIRM))
                                && ((name.equals(GET_CLIPBOARD) && desc.equals("()Ljava/lang/String;"))
                                || (name.equals(SET_CLIPBOARD) && desc.equals("(Ljava/lang/String;)V")))) {
                            owner = "org/lwjglx/Sys";
                            name = name.equals(GET_CLIPBOARD) ? "getClipboardString" : "setClipboardString";
                        } else if (opcode == INVOKESTATIC && owner.startsWith("org/lwjgl/")) {
                            switch (owner + "." + name + desc) {
                                case "org/lwjgl/opengl/GL11.glViewport(IIII)V" -> {
                                    if (panorama) panorama = false;
                                    else if (game) owner = "org/lwjglx/opengl/GL11Compat";
                                }
                                case "org/lwjgl/opengl/GL11.glLoadMatrix(Ljava/nio/FloatBuffer;)V",
                                     "org/lwjgl/opengl/GL11.glMultMatrix(Ljava/nio/FloatBuffer;)V" -> name += "f";
                                case "org/lwjgl/opengl/GL11.glGetDouble(ILjava/nio/DoubleBuffer;)V" -> name += "v";
                                case "org/lwjgl/opengl/GL11.glTexEnv(IILjava/nio/FloatBuffer;)V",
                                     "org/lwjgl/opengl/GL11.glFog(ILjava/nio/FloatBuffer;)V",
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
                        super.visitFieldInsn(PUTFIELD, owner, field("tempDisplay" + axis, "I"), "I");
                    }
                };
            }
        }, 0);
        return writer.toByteArray();
    }
}
