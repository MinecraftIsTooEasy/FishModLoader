package smoke;

import net.xiaoyu233.fml.classloading.Lwjgl3Transformer;
import org.lwjglx.util.glu.GLU;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;

import java.io.File;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.jar.JarFile;

import static org.objectweb.asm.Opcodes.*;

/** Link every direct LWJGL call without initializing a native library or the game. */
public final class Lwjgl3Probe {
    private static final boolean AUTO = "auto".equals(System.getProperty("fish.renderer"));
    private static int bridges;
    private static final boolean MENU = Boolean.getBoolean("fish.vulkan.menu");
    private static final String LEGACY = "org/lwjglx/vulkan/LegacyGL";
    private static final ClassLoader LOADER = Lwjgl3Probe.class.getClassLoader();
    private static final Set<String> checked = new HashSet<>();
    private static final Map<String, Integer> glCalls = new TreeMap<>();
    private static int panoramaCalls, windowCalls, screenshotWidths, screenshotHeights;

    public static void main(String[] args) throws Exception {
        java.awt.Canvas parent = org.lwjglx.opengl.Display.getParent();
        if (parent != null) throw new AssertionError("Unexpected AWT parent for SDL window");
        if (LOADER.getResource("org/lwjgl/opengl/Display.class") != null
                || LOADER.getResource("org/lwjgl/util/glu/GLU.class") != null) {
            throw new AssertionError("LWJGL 2 leaked onto the client classpath");
        }
        verifyJar(new File(args[0]), "net/minecraft/");
        verifyGlBaseline();
        if (AUTO && bridges == 0) throw new AssertionError("No renderer dispatch generated");
        if ((!AUTO && (panoramaCalls != 1 || windowCalls != 8)) || screenshotWidths != 2 || screenshotHeights != 2) {
            throw new AssertionError("Unexpected MITE 196 viewport or screenshot call sites: "
                    + panoramaCalls + "/" + windowCalls + "/" + screenshotWidths + "/" + screenshotHeights);
        }
        var audio = Class.forName("paulscode.sound.libraries.LibraryLWJGLOpenAL", false, LOADER);
        verifyJar(new File(audio.getProtectionDomain().getCodeSource().getLocation().toURI()), "paulscode/");
        verifyProjection();
        System.out.println("Verified " + checked.size() + " LWJGL member references");
    }

    private static void verifyJar(File file, String prefix) throws Exception {
        int before = checked.size();
        try (var jar = new JarFile(file)) {
            for (var entry : java.util.Collections.list(jar.entries())) {
                if (!entry.getName().startsWith(prefix) || !entry.getName().endsWith(".class")) continue;
                try (var in = jar.getInputStream(entry)) {
                    byte[] input = in.readAllBytes();
                    if (prefix.equals("net/minecraft/")) collectGlCalls(input);
                    byte[] bytes = Lwjgl3Transformer.transform(input);
                    new ClassReader(bytes).accept(new ClassVisitor(ASM9) {
                        @Override
                        public MethodVisitor visitMethod(int access, String method, String descriptor,
                                                         String signature, String[] exceptions) {
                            return new MethodVisitor(ASM9) {
                                private final boolean bridge = AUTO && method.startsWith("fish$dispatch$");
                                private boolean selector, gl, vk;

                                @Override
                                public void visitEnd() {
                                    if (!bridge) return;
                                    if (!selector || !gl || !vk) throw new AssertionError("Incomplete dispatch " + method);
                                    bridges++;
                                }

                                @Override
                                public void visitMethodInsn(int op, String owner, String name, String desc, boolean itf) {
                                    check(op, owner, name, desc);
                                    if (bridge) {
                                        selector |= owner.equals("org/lwjglx/opengl/Display") && name.equals("isVulkan");
                                        vk |= owner.equals(LEGACY);
                                        gl |= owner.startsWith("org/lwjgl/opengl/") || owner.equals("org/lwjglx/opengl/GL11Compat")
                                                || owner.startsWith("org/lwjglx/util/glu/");
                                        return;
                                    }
                                    if (MENU && (owner.startsWith("org/lwjgl/opengl/")
                                            || name.equals("gluPerspective") && !owner.equals(LEGACY)))
                                        throw new AssertionError("Native GL in Vulkan preview: " + owner + "." + name);
                                    if (MENU && owner.equals(LEGACY) && name.equals("windowViewport")) windowCalls++;
                                    if (name.equals("glViewport")) {
                                        if (owner.equals("org/lwjglx/opengl/GL11Compat")) {
                                            if (method.equals("renderSkybox") && panoramaCalls == 0) {
                                                throw new AssertionError("Scaled the fixed panorama texture");
                                            }
                                            windowCalls++;
                                        } else if (owner.equals(MENU ? LEGACY : "org/lwjgl/opengl/GL11") && method.equals("renderSkybox")
                                                && entry.getName().equals("net/minecraft/GuiMainMenu.class")) {
                                            if (panoramaCalls != 0) throw new AssertionError("Unscaled skybox restore");
                                            panoramaCalls++;
                                        } else throw new AssertionError("Unscaled viewport in " + method);
                                    }
                                    if (owner.equals("org/lwjglx/opengl/Display")
                                            && (method.equals("screenshotListener") || method.equals("takeScreenshot"))) {
                                        if (name.equals("getFramebufferWidth")) screenshotWidths++;
                                        if (name.equals("getFramebufferHeight")) screenshotHeights++;
                                    }
                                }

                                @Override
                                public void visitFieldInsn(int op, String owner, String name, String desc) {
                                    check(op, owner, name, desc);
                                }
                            };
                        }
                    }, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
                }
            }
        }
        if (checked.size() == before) throw new AssertionError("No references in " + file);
    }

    // Measure original game calls before the bridge changes owners and overloads.
    private static void collectGlCalls(byte[] input) {
        new ClassReader(input).accept(new ClassVisitor(ASM9) {
            @Override
            public MethodVisitor visitMethod(int access, String method, String descriptor,
                                             String signature, String[] exceptions) {
                return new MethodVisitor(ASM9) {
                    @Override
                    public void visitMethodInsn(int op, String owner, String name, String desc, boolean itf) {
                        if (owner.startsWith("org/lwjgl/opengl/") && name.startsWith("gl")) {
                            String key = owner.substring(owner.lastIndexOf('/') + 1) + "." + name + desc;
                            glCalls.merge(key, 1, Integer::sum);
                        }
                    }
                };
            }
        }, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
    }

    private static void verifyGlBaseline() throws Exception {
        try (var in = LOADER.getResourceAsStream("mite-gl.txt")) {
            if (in == null) throw new AssertionError("Missing MITE GL baseline");
            var missing = new TreeSet<>(new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().toList());
            var unexpected = new TreeSet<String>();
            glCalls.forEach((key, count) -> {
                String line = key + " " + count;
                if (!missing.remove(line)) unexpected.add(line);
            });
            if (!missing.isEmpty() || !unexpected.isEmpty()) {
                throw new AssertionError("MITE GL calls changed: missing=" + missing + ", unexpected=" + unexpected);
            }
        }
        System.out.println("Verified " + glCalls.size() + " legacy GL signatures across "
                + glCalls.values().stream().mapToInt(Integer::intValue).sum() + " calls");
    }

    private static void check(int op, String owner, String name, String desc) {
        if (!owner.startsWith("org/lwjgl/") && !owner.startsWith("org/lwjglx/")) return;
        String key = owner + "." + name + desc;
        if (!checked.add(key)) return;
        try {
            Class<?> type = Class.forName(owner.replace('/', '.'), false, LOADER);
            var lookup = MethodHandles.publicLookup();
            if (op == GETFIELD) {
                lookup.findGetter(type, name, MethodType.fromMethodDescriptorString("()" + desc, LOADER).returnType());
                return;
            }
            MethodType signature = MethodType.fromMethodDescriptorString(desc, LOADER);
            switch (op) {
                case INVOKESTATIC -> lookup.findStatic(type, name, signature);
                case INVOKESPECIAL -> lookup.findConstructor(type, signature);
                case INVOKEVIRTUAL -> lookup.findVirtual(type, name, signature);
                default -> throw new AssertionError("Unexpected opcode " + op + " for " + key);
            }
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("Unresolved " + key, e);
        }
    }

    private static void verifyProjection() {
        var model = FloatBuffer.wrap(new float[]{1,0,0,0, 0,1,0,0, 0,0,1,0, 2,-3,4,1});
        var projection = FloatBuffer.wrap(new float[]{2,0,0,0, 0,2,0,0, 0,0,1,0, 0,0,0,1});
        var viewport = IntBuffer.wrap(new int[]{10, 20, 800, 600});
        var result = FloatBuffer.allocate(3);
        var screen = FloatBuffer.allocate(4).position(1);
        if (!GLU.gluProject(-1.75f, 3, -5, model, projection, viewport, screen)
                || screen.position() != 1 || screen.get(1) != 610 || screen.get(2) != 320 || screen.get(3) != 0)
            throw new AssertionError("Invalid GLU projection");
        if (!GLU.gluUnProject(610, 320, 0, model, projection, viewport, result)
                || result.get(0) != -1.75f || result.get(1) != 3 || result.get(2) != -5
                || GLU.gluUnProject(0, 0, 0, model, FloatBuffer.allocate(16), viewport, result)) {
            throw new AssertionError("Invalid GLU unprojection");
        }
    }
}
