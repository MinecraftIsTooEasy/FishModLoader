package net.xiaoyu233.fml.classloading;

import net.fabricmc.api.EnvType;
import net.fabricmc.loader.api.MappingResolver;
import net.xiaoyu233.fml.mapping.RuntimeNamespace;
import org.moddedmite.fishloader.mapping.RuntimeMappings;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Label;
import org.objectweb.asm.Opcodes;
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
    private static final boolean MENU_ONLY = Boolean.getBoolean("fish.vulkan.menu");
    private static final boolean AUTO = "auto".equalsIgnoreCase(Selection.MODE);
    private static final boolean LEGACY = AUTO || "vulkan".equalsIgnoreCase(Selection.MODE);

    // Freeze both sides before mod setup without loading the mapping-dependent outer class.
    public static final class Selection {
        static final String MODE = System.getProperty("fish.renderer", "opengl").strip();

        public static void initialize(ClassLoader client) throws ClassNotFoundException {
            Class.forName("org.lwjglx.graphics.RendererMode", true, client);
        }
    }

    private static final String LEGACY_GL = "org/lwjglx/vulkan/LegacyGL";
    private static final String CAPS = "org/lwjglx/vulkan/LegacyCapabilities";
    private static final String DISPLAY = "org/lwjglx/opengl/Display";
    private static final MappingResolver MAPPINGS = RuntimeMappings.namespace() == RuntimeNamespace.NAMED
            ? RuntimeMappings.resolver() : null;
    private static final String CLIENT = type("Minecraft");
    static final String CLIENT_CLASS = CLIENT.replace('/', '.');
    private static final String GL_HELPER = type("OpenGlHelper");
    private static final String MENU = type("GuiMainMenu");
    private static final String CHUNK = type("WorldRenderer");
    private static final String LOAD_WORLD = method("Minecraft", "loadWorld", "(Lnet/minecraft/WorldClient;Ljava/lang/String;)V");
    private static final String BUTTON = type("GuiButton");
    private static final String ENABLED = MAPPINGS == null ? "enabled"
            : MAPPINGS.mapFieldName("intermediary", "net.minecraft.GuiButton", "enabled", "Z");
    private static final String WORLD_BUTTONS = method("GuiMainMenu", "addSingleplayerMultiplayerButtons", "(II)V");
    private static final String DEMO_BUTTONS = method("GuiMainMenu", "addDemoButtons", "(II)V");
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

    private static boolean legacyCall(String owner, String name) {
        return switch (owner) {
            case "org/lwjgl/opengl/GL11", "org/lwjgl/opengl/GL13", "org/lwjgl/opengl/ARBMultitexture",
                    "org/lwjgl/opengl/ARBOcclusionQuery", "org/lwjgl/opengl/ARBVertexBufferObject" -> true;
            case "org/lwjgl/opengl/GL14" -> name.equals("glBlendFuncSeparate");
            case "org/lwjgl/opengl/GL15" -> switch (name) {
                case "glGenBuffers", "glBindBuffer", "glBufferData", "glDeleteBuffers" -> true;
                default -> false;
            };
            case "org/lwjgl/util/glu/Project", "org/lwjgl/util/glu/GLU" -> name.equals("gluPerspective");
            default -> false;
        };
    }

    private static String legacyName(String name) {
        return name.endsWith("ARB") ? name.substring(0, name.length() - 3) : name;
    }

    private static final class Types extends Remapper {
        private final AutoDispatch dispatch;

        Types(AutoDispatch dispatch) {
            super(ASM9);
            this.dispatch = dispatch;
        }

        @Override
        public Object mapValue(Object value) {
            if (value instanceof Handle h && h.getTag() == org.objectweb.asm.Opcodes.H_INVOKESTATIC
                    && h.getOwner().startsWith("org/lwjgl/openal/")) {
                value = new Handle(h.getTag(), audioOwner(h.getOwner(), h.getName(), h.getDesc()),
                        h.getName(), h.getDesc(), h.isInterface());
            }
            if (LEGACY && value instanceof Handle h && h.getTag() == org.objectweb.asm.Opcodes.H_INVOKESTATIC
                    && legacyCall(h.getOwner(), h.getName())) {
                if (AUTO) return dispatch.target(h.getOwner(), h.getName(), h.getDesc(), false);
                value = new Handle(h.getTag(), LEGACY_GL, legacyName(h.getName()), h.getDesc(), false);
            }
            return super.mapValue(value);
        }

        @Override
        public String mapMethodName(String owner, String name, String descriptor) {
            if (owner.startsWith("org/lwjgl/openal/AL")) {
                return switch (owner + "." + name + descriptor) {
                    case "org/lwjgl/openal/AL10.alListener(ILjava/nio/FloatBuffer;)V",
                         "org/lwjgl/openal/AL10.alGetListener(ILjava/nio/FloatBuffer;)V",
                         "org/lwjgl/openal/AL10.alSource(IILjava/nio/FloatBuffer;)V",
                         "org/lwjgl/openal/AL10.alGetSource(IILjava/nio/FloatBuffer;)V",
                         "org/lwjgl/openal/AL11.alBuffer(IILjava/nio/FloatBuffer;)V",
                         "org/lwjgl/openal/AL11.alGetBuffer(IILjava/nio/FloatBuffer;)V" -> name + "fv";
                    case "org/lwjgl/openal/AL11.alSource(IILjava/nio/IntBuffer;)V",
                         "org/lwjgl/openal/AL11.alBuffer(IILjava/nio/IntBuffer;)V",
                         "org/lwjgl/openal/AL11.alGetBuffer(IILjava/nio/IntBuffer;)V" -> name + "iv";
                    case "org/lwjgl/openal/AL10.alSourceStop(Ljava/nio/IntBuffer;)V",
                         "org/lwjgl/openal/AL10.alSourcePlay(Ljava/nio/IntBuffer;)V",
                         "org/lwjgl/openal/AL10.alSourcePause(Ljava/nio/IntBuffer;)V",
                         "org/lwjgl/openal/AL10.alSourceRewind(Ljava/nio/IntBuffer;)V",
                         "org/lwjgl/openal/AL10.alGetDouble(ILjava/nio/DoubleBuffer;)V",
                         "org/lwjgl/openal/AL10.alGetInteger(ILjava/nio/IntBuffer;)V",
                         "org/lwjgl/openal/AL10.alGetFloat(ILjava/nio/FloatBuffer;)V" -> name + "v";
                    default -> name;
                };
            }
            return owner.startsWith("org/lwjgl/opengl/GL")
                    ? LegacyGlMethods.map(owner, name, descriptor) : name;
        }

        @Override
        public String map(String type) {
            if (type.startsWith("org/lwjgl/util/vector/")) {
                return type.replace("org/lwjgl/", "org/lwjglx/");
            }
            return switch (type) {
                case "org/lwjgl/util/glu/GLU", "org/lwjgl/util/glu/Project", "org/lwjgl/util/glu/Registry",
                     "org/lwjgl/util/glu/Util", "org/lwjgl/util/glu/MipMap", "org/lwjgl/util/glu/Quadric",
                     "org/lwjgl/util/glu/Sphere", "org/lwjgl/util/glu/Cylinder", "org/lwjgl/util/glu/Disk",
                     "org/lwjgl/util/glu/PartialDisk" -> type.replace("org/lwjgl/", "org/lwjglx/");
                case "org/lwjgl/opengl/GLContext" -> LEGACY ? CAPS : "org/lwjgl/opengl/GL";
                case "org/lwjgl/opengl/ContextCapabilities" -> LEGACY ? CAPS : "org/lwjgl/opengl/GLCapabilities";
                case "org/lwjgl/Sys", "org/lwjgl/LWJGLException",
                     "org/lwjgl/input/Keyboard", "org/lwjgl/input/Mouse",
                     "org/lwjgl/opengl/Display", "org/lwjgl/opengl/DisplayMode", "org/lwjgl/opengl/PixelFormat",
                     "org/lwjgl/openal/ALCcontext", "org/lwjgl/openal/ALCdevice" ->
                        type.replace("org/lwjgl/", "org/lwjglx/");
                default -> type;
            };
        }
    }

    private static String audioOwner(String owner, String name, String desc) {
        // Keep native LWJGL 3 calls (long handles) and their capability APIs untouched.
        if (owner.equals("org/lwjgl/openal/ALC10") && (desc.contains("Lorg/lwjgl/openal/ALCdevice;")
                || desc.contains("Lorg/lwjgl/openal/ALCcontext;"))) return "org/lwjglx/openal/ALC10";
        if (owner.equals("org/lwjgl/openal/AL")) {
            return switch (name) {
                case "create", "destroy", "isCreated", "getDevice", "getContext" -> "org/lwjglx/openal/AL";
                default -> owner;
            };
        }
        return switch (owner + "." + name + desc) {
            case "org/lwjgl/openal/AL10.alIsExtensionPresent(Ljava/lang/String;)Z",
                 "org/lwjgl/openal/AL10.alGetEnumValue(Ljava/lang/String;)I",
                 "org/lwjgl/openal/AL11.alGetBufferi(II)I",
                 "org/lwjgl/openal/AL11.alGetBufferf(II)F",
                 "org/lwjgl/openal/AL11.alGetListeneri(ILjava/nio/FloatBuffer;)V" -> "org/lwjglx/openal/AudioCompat";
            default -> owner;
        };
    }

    private Lwjgl3Transformer() {}

    static byte[] transformAfterMixin(EnvType environment, String name, byte[] bytes) {
        if (environment == EnvType.SERVER) {
            return name.equals(CLIENT_CLASS) ? transformServerClientClass(bytes) : bytes;
        }
        if (name.startsWith("org.lwjgl.") || name.startsWith("org.lwjglx.")
                || name.startsWith("org.objectweb.asm.") || name.startsWith("org.spongepowered.asm.")
                || name.startsWith("net.xiaoyu233.fml.classloading.")) return bytes;
        return transform(bytes);
    }

    // The dedicated server reads static fields on Minecraft before the first tick.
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

    private static Handle glTarget(String owner, String name, String desc, boolean window) {
        switch (owner + "." + name + desc) {
            case "org/lwjgl/opengl/GL11.glViewport(IIII)V" -> {
                if (window) owner = "org/lwjglx/opengl/GL11Compat";
            }
            case "org/lwjgl/opengl/ARBOcclusionQuery.glGetQueryObjectuARB(IILjava/nio/IntBuffer;)V" ->
                    name = "glGetQueryObjectuivARB";
            case "org/lwjgl/opengl/GL11.glColorPointer(IZILjava/nio/ByteBuffer;)V",
                 "org/lwjgl/opengl/GL11.glNormalPointer(ILjava/nio/ByteBuffer;)V",
                 "org/lwjgl/opengl/GL11.glTexCoordPointer(IILjava/nio/FloatBuffer;)V",
                 "org/lwjgl/opengl/GL11.glTexCoordPointer(IILjava/nio/ShortBuffer;)V",
                 "org/lwjgl/opengl/GL11.glVertexPointer(IILjava/nio/FloatBuffer;)V" ->
                    owner = "org/lwjglx/opengl/GL11Compat";
        }
        return new Handle(Opcodes.H_INVOKESTATIC, owner, name, desc, false);
    }

    // Emit one typed trampoline per distinct call in auto mode only. Both paths use the
    // original descriptor, including wide arguments and buffer overloads. No boxing or reflection.
    private static final class AutoDispatch {
        private final ClassReader reader;
        private final ClassWriter writer;
        private final Types types = new Types(this);
        private final java.util.Map<Handle, Handle> targets = new java.util.LinkedHashMap<>();

        AutoDispatch(ClassReader reader, ClassWriter writer) {
            this.reader = reader;
            this.writer = writer;
        }

        Handle target(String owner, String name, String desc, boolean window) {
            var gl = glTarget(owner, name, desc, window);
            return targets.computeIfAbsent(gl, key -> {
                boolean itf = (reader.getAccess() & Opcodes.ACC_INTERFACE) != 0;
                var local = new Handle(Opcodes.H_INVOKESTATIC, reader.getClassName(),
                        "fish$dispatch$" + targets.size(), desc, itf);
                String vk = window && name.equals("glViewport") ? "windowViewport" : legacyName(name);
                emit(local, vk, key);
                return local;
            });
        }

        private void emit(Handle local, String vk, Handle gl) {
            String desc = local.getDesc();
            int access = local.isInterface() ? Opcodes.ACC_PUBLIC : Opcodes.ACC_PRIVATE;
            var method = writer.visitMethod(access | Opcodes.ACC_STATIC | Opcodes.ACC_SYNTHETIC,
                    local.getName(), desc, null, null);
            method.visitCode();
            var fallback = new Label();
            method.visitMethodInsn(INVOKESTATIC, DISPLAY, "isVulkan", "()Z", false);
            method.visitJumpInsn(Opcodes.IFEQ, fallback);
            forward(method, LEGACY_GL, vk, desc);
            method.visitLabel(fallback);
            method.visitFrame(Opcodes.F_SAME, 0, null, 0, null);
            forward(method, types.mapType(gl.getOwner()), types.mapMethodName(gl.getOwner(), gl.getName(), desc), desc);
            int slots = (Type.getArgumentsAndReturnSizes(desc) >> 2) - 1;
            method.visitMaxs(Math.max(2, slots), slots);
            method.visitEnd();
        }

        private static void forward(MethodVisitor mv, String owner, String name, String desc) {
            int slot = 0;
            for (var arg : Type.getArgumentTypes(desc)) {
                mv.visitVarInsn(arg.getOpcode(Opcodes.ILOAD), slot);
                slot += arg.getSize();
            }
            mv.visitMethodInsn(INVOKESTATIC, owner, name, desc, false);
            mv.visitInsn(Type.getReturnType(desc).getOpcode(Opcodes.IRETURN));
        }
    }

    private static byte[] rewrite(ClassReader reader) {
        boolean game = reader.getClassName().startsWith("net/minecraft/") || reader.getClassName().equals(GL_HELPER);
        ClassWriter writer = new ClassWriter(reader, 0);
        var dispatch = AUTO ? new AutoDispatch(reader, writer) : null;
        reader.accept(new ClassRemapper(writer, AUTO ? dispatch.types : new Types(null)) {
            @Override
            public MethodVisitor visitMethod(int access, String method, String descriptor, String signature, String[] exceptions) {
                var visitor = super.visitMethod(access, method, descriptor, signature, exceptions);
                return new MethodVisitor(ASM9, visitor) {
                    @Override
                    public void visitCode() {
                        super.visitCode();
                        // RenderGlobal never receives the null world when returning to the menu.
                        if (LEGACY && className.equals(CLIENT) && method.equals(LOAD_WORLD)
                                && descriptor.equals("(L" + type("WorldClient") + ";Ljava/lang/String;)V"))
                            super.visitMethodInsn(INVOKESTATIC, DISPLAY, "releaseChunks", "()V", false);
                    }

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
                        // R196 adds only world entry buttons in these two helpers. Disable them at insertion
                        // after the game has applied its own resource pack and Java version checks.
                        if (LEGACY && MENU_ONLY && className.equals(MENU)
                                && (method.equals(WORLD_BUTTONS) || method.equals(DEMO_BUTTONS))
                                && owner.equals("java/util/List") && name.equals("add") && desc.equals("(Ljava/lang/Object;)Z")) {
                            super.visitInsn(DUP);
                            super.visitInsn(ICONST_0);
                            super.visitFieldInsn(PUTFIELD, BUTTON, ENABLED, "Z");
                        }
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
                            if (legacyCall(owner, name)) {
                                boolean window = game && !panorama;
                                if (name.equals("glViewport")) panorama = false;
                                if (LEGACY && className.equals(CHUNK) && name.equals("glNewList") && desc.equals("(II)V")) {
                                    super.visitMethodInsn(INVOKESTATIC, DISPLAY, "beginChunkList", desc, false);
                                    return;
                                }
                                if (LEGACY && !AUTO) {
                                    owner = LEGACY_GL;
                                    name = window && name.equals("glViewport") ? "windowViewport" : legacyName(name);
                                } else {
                                    var target = AUTO ? dispatch.target(owner, name, desc, window)
                                            : glTarget(owner, name, desc, window);
                                    owner = target.getOwner();
                                    name = target.getName();
                                    itf = target.isInterface();
                                }
                            } else if (owner.startsWith("org/lwjgl/openal/")) {
                                owner = audioOwner(owner, name, desc);
                            } else if (!game && owner.equals("org/lwjgl/opengl/Display")
                                    && ((name.equals("destroy") || name.equals("create")) && desc.equals("()V")
                                    || name.equals("create") && desc.equals("(Lorg/lwjgl/opengl/PixelFormat;)V"))) {
                                // Minecraft owns the SDL window. Legacy helpers may only borrow it.
                                owner = DISPLAY + "$Shared";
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
