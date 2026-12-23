package org.lwjglx.vulkan;

import org.lwjglx.graphics.TerrainLightingScope;
import org.lwjglx.opengl.Display;
import org.lwjglx.opengl.DisplayMode;
import org.moddedmite.fishloader.builtin.raytracing.scene.SectionKey;
import org.moddedmite.fishloader.builtin.raytracing.scene.SectionSurface;

import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.nio.ShortBuffer;

import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL12.GL_BGRA;
import static org.lwjgl.opengl.GL12.GL_UNSIGNED_INT_8_8_8_8_REV;
import static org.lwjgl.opengl.GL13.GL_TEXTURE0;
import static org.lwjgl.opengl.GL13.GL_TEXTURE1;

/** Opt-in pixel test using the game display path, without a save or a Minecraft process. */
public final class TerrainLightingProbe {
    private static final String MODE = System.getProperty("fish.rt.mode", "off");
    private static final boolean QUALITY = "quality".equals(MODE);
    private static final boolean GI = QUALITY || "gi".equals(MODE) || "native-gi".equals(MODE);
    private static final boolean WATER = GI || "water".equals(MODE) || "native-water".equals(MODE);
    private static final boolean NATIVE = "native".equals(MODE) || MODE.startsWith("native-");
    private static final boolean COMPUTE = NATIVE || WATER || "compute".equals(System.getProperty("fish.rt.mode"));
    public static void main(String[] args) throws Exception {
        Display.setTitle("FishLoader terrain lighting probe");
        Display.setDisplayMode(new DisplayMode(320, 160));
        try {
            Display.create();
            if (!Display.isVulkan()) {
                if (Display.beginTerrainLighting() != null) throw new AssertionError("OpenGL received a terrain scope");
                System.out.println("OpenGL skipped terrain lighting");
                return;
            }
            LegacyGL.glEnable(GL_DEPTH_TEST);
            LegacyGL.glActiveTexture(GL_TEXTURE1);
            LegacyGL.glEnable(GL_TEXTURE_2D);
            LegacyGL.glBindTexture(GL_TEXTURE_2D, LegacyGL.glGenTextures());
            LegacyGL.glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, 1, 1, 0, GL_BGRA,
                    GL_UNSIGNED_INT_8_8_8_8_REV, IntBuffer.wrap(new int[]{-1}));
            LegacyGL.glActiveTexture(GL_TEXTURE0);
            int chunk = compile(true);
            int other = compile(false);
            var renderer = LegacyGL.scene().renderer;
            for (int frame = 0; frame < 3; frame++) {
                draw(chunk, 0);
                try (var scope = Display.beginTerrainLighting()) {
                    draw(chunk, 1);
                    draw(chunk, 2);
                    try (var nested = Display.beginTerrainLighting()) {
                        draw(chunk, 3);
                    }
                    LegacyGL.glEnable(GL_BLEND);
                    LegacyGL.glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
                    draw(chunk, 4);
                    LegacyGL.glDisable(GL_BLEND);
                    draw(other, 5);
                    LegacyGL.glDepthMask(false);
                    draw(chunk, 6);
                    LegacyGL.glDepthMask(true);
                    LegacyGL.glActiveTexture(GL_TEXTURE1);
                    LegacyGL.glDisable(GL_TEXTURE_2D);
                    draw(chunk, 7);
                    LegacyGL.glEnable(GL_TEXTURE_2D);
                    LegacyGL.glActiveTexture(GL_TEXTURE0);
                }
                draw(chunk, 8);
                check(renderer.captureFrame());
            }
            if (LegacyGL.scene().grid != null) throw new AssertionError("Debug pass allocated a grid");
            checkGrid(renderer, chunk);
            checkShadows(renderer, chunk);
            checkSunPath(renderer, chunk);
            if (COMPUTE) checkHistory(renderer, chunk);
            if (QUALITY) checkQuality(renderer, chunk);
            checkDetails(renderer, chunk);
            if (COMPUTE) checkSplitPass(renderer, chunk, other);
            if (WATER) checkWater(renderer, chunk);
            if (GI) checkBounce(renderer, chunk);
            if (renderer.staticUploads() != 2) throw new AssertionError("Re-uploaded a display list");
            System.out.println("Terrain lighting pixels passed on " + renderer.adapter()
                    + ", batching=" + renderer.terrainBatching());
        } finally {
            Display.destroy();
        }
    }

    private static void checkGrid(VulkanRenderer renderer, int chunk) {
        // At this distance a float cannot retain the sub-block offset. Straddle an exact section seam.
        int sx = -1_000_000;
        int[] words = new int[128];
        for (int frame = 0; frame < 12; frame++) {
            LegacyGL.glLoadIdentity();
            LegacyGL.glTranslatef(0, 0, -.125f);
            TerrainLightingScope.Voxels grid;
            try (var scope = Display.beginTerrainLighting()) {
                grid = scope.voxels(sx * 16.0, 66.5, 3.5);
                if (grid == null) throw new AssertionError("Missing voxel grid");
                // Only update on the first of each pair. Both frame slots must show the same result.
                int word = (2 * 256 + 2 * 16) >> 5;
                if (frame == 0) {
                    words[word] = 1;
                    grid.put(sx, 4, 0, words);
                }
                words[word] = 1 << 15;
                switch (frame) {
                    case 0, 4, 10 -> grid.put(sx - 1, 4, 0, words);
                    case 2 -> grid.put(sx - 1, 4, 0, new int[128]);
                    case 6 -> grid.put(sx - 1, 4, 0, null);
                    case 8 -> grid.put(sx + 7, 4, 0, words);
                }
                words[word] = 0;
                LegacyGL.glTranslatef(-2f / 9, 0, -.5f);
                LegacyGL.glCallList(chunk);
                LegacyGL.glTranslatef(4f / 9, 0, 0);
                LegacyGL.glCallList(chunk);
            }
            try {
                grid.put(sx, 4, 0, null);
                throw new AssertionError("Closed scope allowed a late edit");
            } catch (IllegalStateException expected) {
                // Page contents are frozen through submission.
            }
            try (var second = Display.beginTerrainLighting()) {
                if (second.voxels(0, 0, 0) != null) throw new AssertionError("Second view changed a frozen grid");
                draw(chunk, 4);
            }
            var capture = renderer.captureFrame();
            int left = switch (frame / 2) {
                case 1 -> 0xff6b29;    // known air
                case 3, 4 -> 0xffffff; // invalid or wrong ring label
                default -> 0x40ff52;   // occupied
            };
            checkColor(capture, frame, 3, left);
            checkColor(capture, frame, 4, 0xffffff);
            checkColor(capture, frame, 5, 0x4780ff);
        }
    }

    private static int[] page(int x, int y, int z) {
        int[] words = new int[128];
        int bit = x + 16 * (z + 16 * y);
        words[bit >> 5] = 1 << (bit & 31);
        return words;
    }

    private static void checkShadows(VulkanRenderer renderer, int chunk) {
        int[] light = new int[256];
        java.util.Arrays.fill(light, 0xffffffff);
        light[8] = 0xff804020; // torch contribution at sky level zero
        for (int frame = 0; frame < 12; frame++) {
            LegacyGL.glActiveTexture(GL_TEXTURE1);
            // Frame zero still has the synthetic 1x1 lightmap. It must bypass the shadow variant.
            if (frame == 1) LegacyGL.glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, 16, 16, 0, GL_BGRA,
                    GL_UNSIGNED_INT_8_8_8_8_REV, IntBuffer.wrap(light));
            LegacyGL.glMatrixMode(GL_TEXTURE);
            LegacyGL.glLoadIdentity();
            LegacyGL.glTranslatef(8.5f / 16, (frame == 5 ? .5f : 15.5f) / 16, 0);
            LegacyGL.glMatrixMode(GL_MODELVIEW);
            LegacyGL.glActiveTexture(GL_TEXTURE0);
            LegacyGL.glLoadIdentity();
            try (var scope = Display.beginTerrainLighting()) {
                var grid = scope.voxels(8.5, 8.5, 15.5);
                if (grid == null) throw new AssertionError("Missing shadow grid");
                grid.sun(0, 3, frame == 6 ? -4 : 4, frame == 7 ? 0 : .6f);
                // Only the receiver is drawn. The occluder crosses a page boundary behind the camera.
                grid.put(0, 0, 0, frame == 8 ? new int[128] : page(8, 8, 14));
                switch (frame) {
                    case 0, 5, 11 -> grid.put(0, 0, 1, page(8, 10, 1));
                    case 3 -> grid.put(0, 0, 1, new int[128]);
                    case 10 -> grid.put(0, 0, 1, null);
                }
                LegacyGL.glTranslatef(0, 0, frame == 9 ? -.55f : -.5f);
                LegacyGL.glCallList(chunk);
            }
            int rgb = switch (frame) {
                case 1, 2, 11 -> 0xb38c79; // white - 60% of (white - torch)
                case 5 -> 0x804020; // zero sky, unchanged
                default -> 0xffffff;
            };
            checkColor(renderer.captureFrame(), frame, 4, rgb);
        }
    }

    /** R196 sun vectors. Exercise the section height bounds, both X signs and a vertical ray. */
    private static void checkSunPath(VulkanRenderer renderer, int chunk) {
        for (int frame = 0; frame < 9; frame++) {
            LegacyGL.glLoadIdentity();
            LegacyGL.glRotatef(90, 1, 0, 0);
            try (var scope = Display.beginTerrainLighting()) {
                var grid = scope.voxels(8.5, 15.5, 8.5);
                if (grid == null) throw new AssertionError("Missing sun grid");
                grid.sun(frame < 2 ? 0 : frame == 3 ? -4 : 4, 3, 0, .6f);
                grid.put(0, 0, 0, page(8, 14, 8));
                grid.put(0, 1, 0, switch (frame) {
                    case 0 -> page(8, 2, 8); // noon
                    case 4 -> null;           // unknown before a known blocker
                    case 5 -> page(9, 4, 7); // different Z band
                    default -> new int[128];
                });
                grid.put(1, 1, 0, switch (frame) {
                    case 5 -> new int[128];
                    case 6 -> page(13, 14, 8); // beyond 24
                    case 7 -> page(10, 12, 8); // within the fade
                    default -> page(1, 5, 8);
                });
                grid.put(-1, 1, 0, page(15, 5, 8));
                LegacyGL.glTranslatef(0, -.5f, 0);
                LegacyGL.glRotatef(-90, 1, 0, 0);
                LegacyGL.glCallList(chunk);
            }
            var capture = renderer.captureFrame();
            int expected = switch (frame) {
                case 0, 2, 3, 8 -> 0xb38c79;
                case 7 -> 0xd5c0b6; // t = (26 - 8.5) / 0.8 = 21.875
                default -> 0xffffff;
            };
            checkColor(capture, frame, 4, expected);
        }
    }

    private static void geometry(TerrainLightingScope.Voxels grid, int[] blocker) {
        if (!NATIVE || !grid.wantsGeometry()) return;
        var surface = new SectionSurface();
        surface.detailed(0, 0, 0, detail(8, 8, 14, 0));
        surface.detailed(0, 0, 1, blocker);
        publish(grid, surface);
    }

    private static void publish(TerrainLightingScope.Voxels grid, SectionSurface surface) {
        var mesh = surface.snapshot(new SectionKey(0, 0, 0));
        float[][] positions = new float[mesh.instances().size()][];
        int[] translations = new int[3 * positions.length];
        for (int i = 0; i < positions.length; i++) {
            var part = mesh.instances().get(i);
            positions[i] = part.xyz();
            translations[3*i] = part.x();
            translations[3*i+1] = part.y();
            translations[3*i+2] = part.z();
        }
        grid.geometry(positions, translations, mesh.solidInstances());
    }

    // A small change of sun elevation moves the ray into an upper slab. The full
    // light, one-half blend and immediate history rejection have distinct colors.
    private static void checkHistory(VulkanRenderer renderer, int chunk) {
        LegacyGL.glMatrixMode(GL_PROJECTION);
        LegacyGL.glScalef(1, 100, 1);
        LegacyGL.glMatrixMode(GL_MODELVIEW);
        for (int i = 0; i < 12; i++) {
            if (i == 6) {
                draw(chunk, 4);
                checkColor(renderer.captureFrame(), 306, 4, 0xffffff);
                if (renderer.traced()) throw new AssertionError("Unmarked frame dispatched");
                continue;
            }
            if (i == 9) Display.setDisplayMode(new DisplayMode(351, 181));
            LegacyGL.glLoadIdentity();
            try (var scope = Display.beginTerrainLighting()) {
                var grid = scope.voxels(8.5, 8.47, 15.5, true);
                grid.compute(i == 0 || i == 2);
                grid.sun(0, i == 0 ? .009f : .011f, 1, .6f);
                grid.details(new float[16], new float[16]);
                grid.put(0, 0, 0, detail(8, 8, 14, 0));
                var blocker = i == 4 ? null : detail(8, 8, 1, 48);
                grid.put(0, 0, 1, blocker);
                geometry(grid, blocker);
                LegacyGL.glTranslatef(0, 0, -.5f);
                LegacyGL.glCallList(chunk);
            }
            // A later draw behind the receiver must fail depth. Clearing depth must restore visibility.
            if (i == 11) LegacyGL.glClear(GL_DEPTH_BUFFER_BIT);
            draw(chunk, 4);
            draw(chunk, 6);
            var capture = renderer.captureFrame();
            if (i == 9 && (capture.width() != Display.getFramebufferWidth()
                    || capture.height() != Display.getFramebufferHeight())) throw new AssertionError("Stale target size");
            if (NATIVE && !renderer.tracedNative()) throw new AssertionError("Missing native sun trace " + i);
            boolean history = i == 1 || i == 3 || i == 8 || i == 10 || i == 11;
            if (!renderer.traced() || renderer.reusedHistory() != history)
                throw new AssertionError("Unexpected history for frame " + i);
            checkColor(capture, 300 + i, 4, switch (i) {
                case 0, 4, 11 -> 0xffffff;
                case 1 -> 0xd9c6bc;
                default -> 0xb38c79;
            });
            checkColor(capture, 300 + i, 6, 0xffffff);
        }
        LegacyGL.glMatrixMode(GL_PROJECTION);
        LegacyGL.glLoadIdentity();
        LegacyGL.glMatrixMode(GL_MODELVIEW);
    }

    private static int channel(VulkanRenderer.Capture capture, int rgb) {
        int offset = (capture.height() / 2 * capture.width() + capture.width() / 2) * 4;
        return capture.pixels()[offset + (capture.bgra() ? 2 - rgb : rgb)] & 255;
    }

    private static void checkQuality(VulkanRenderer renderer, int chunk) {
        // The receiver spans two adjacent cubes. The sun disk is half occluded at X=9,
        // completely clear at 8.5 and completely blocked at 9.5.
        int[] receiver = detail(8, 8, 14, 0);
        int[] other = detail(9, 8, 14, 0);
        for (int j = 0; j < receiver.length; j++) receiver[j] |= other[j];
        int[] blocker = detail(9, 8, 7, 0);
        int[] empty = new int[1152];
        int low = 255, high = 0;
        for (int i = 0; i < 31; i++) {
            LegacyGL.glLoadIdentity();
            double x = i == 0 ? 8.5 : i >= 26 ? 9.5 : 9;
            try (var scope = Display.beginTerrainLighting()) {
                var grid = scope.voxels(x, 8.3, 15.5, true);
                grid.compute(i == 0);
                // Last frame also covers the clipped disk at the horizon.
                grid.sun(0, i == 30 ? .01f : .04f, 1, .6f);
                grid.details(new float[16], new float[16]);
                grid.reflections(new float[64]);
                grid.put(0, 0, 0, receiver);
                grid.put(0, 0, 1, i == 28 ? empty : blocker);
                LegacyGL.glTranslatef(0, 0, -.5f);
                LegacyGL.glCallList(chunk);
            }
            var image = renderer.captureFrame();
            if (!renderer.traced() || renderer.reusedHistory() != (i > 0 && i < 28))
                throw new AssertionError("Incorrect quality history at " + i);
            if (i == 0 || i == 28) checkColor(image, 700 + i, 4, 0xffffff);
            if (i >= 26 && i != 28) checkColor(image, 700 + i, 4, 0xb38c79);
            if (i >= 10 && i < 26) {
                int b = channel(image, 2);
                low = Math.min(low, b);
                high = Math.max(high, b);
            }
        }
        if (low < 165 || high > 238 || high - low > 12)
            throw new AssertionError("Unstable penumbra " + low + ".." + high);
        System.out.println("Penumbra blue channel over 16 frames " + low + ".." + high);
        checkSky(renderer, chunk);
    }

    private static void checkSky(VulkanRenderer renderer, int chunk) {
        // Known air above an upward face admits blue sky. Unknown pages and a
        // solid roof must remove that contribution without carrying old energy.
        int[] light = new int[256];
        java.util.Arrays.fill(light, 0xff606060);
        light[8] = 0xff202020;
        LegacyGL.glActiveTexture(GL_TEXTURE1);
        LegacyGL.glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, 16, 16, 0, GL_BGRA,
                GL_UNSIGNED_INT_8_8_8_8_REV, IntBuffer.wrap(light));
        LegacyGL.glActiveTexture(GL_TEXTURE0);
        float[] palette = new float[64];
        palette[62] = 1;
        int[] empty = new int[1152], roof = new int[1152];
        java.util.Arrays.fill(roof, 0, 8, -1);
        for (int i = 0; i < 21; i++) {
            if (i == 18) {
                palette[60] = 1;
                palette[62] = 0;
            }
            palette[63] = i / 20f;
            LegacyGL.glLoadIdentity();
            LegacyGL.glRotatef(90, 1, 0, 0);
            try (var scope = Display.beginTerrainLighting()) {
                var grid = scope.voxels(8.5, 15.5, 8.5, true);
                grid.compute(i == 0);
                grid.reflections(palette);
                grid.sun(0, 1, 0, .6f);
                grid.details(new float[16], new float[16]);
                for (int y = 0; y <= 2; y++)
                    for (int z = -1; z <= 1; z++) for (int x = -1; x <= 1; x++) {
                        int[] page = y == 0 && x == 0 && z == 0 ? detail(8, 14, 8, 0) : empty;
                        if (y > 0 && i >= 19) page = i == 19 ? null : roof;
                        grid.put(x, y, z, page);
                    }
                LegacyGL.glTranslatef(0, -.5f, 0);
                LegacyGL.glRotatef(-90, 1, 0, 0);
                LegacyGL.glCallList(chunk);
            }
            var image = renderer.captureFrame();
            int sky = channel(image, 2) - channel(image, 0);
            if (renderer.reusedHistory() != (i > 0 && i < 18))
                throw new AssertionError("Sky discontinuity or wave clock affected history at " + i);
            if ((i == 17 && sky < 7) || (i == 18 && sky > -7) || (i >= 19 && Math.abs(sky) > 2))
                throw new AssertionError("Sky leak or missing energy at " + i + ", gain " + sky);
            if (i >= 17) System.out.println("Sky blue gain at " + i + " = " + sky);
        }
        java.util.Arrays.fill(light, -1);
        light[8] = 0xff804020;
        LegacyGL.glActiveTexture(GL_TEXTURE1);
        LegacyGL.glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, 16, 16, 0, GL_BGRA,
                GL_UNSIGNED_INT_8_8_8_8_REV, IntBuffer.wrap(light));
        LegacyGL.glActiveTexture(GL_TEXTURE0);
    }

    private static int[] detail(int x, int y, int z, int code) {
        int[] words = java.util.Arrays.copyOf(page(x, y, z), 1152);
        int bit = x + 16 * (z + 16 * y);
        words[128 + (bit >> 2)] = code << (8 * (bit & 3));
        return words;
    }

    // Independent geometry for the test pieces. Parameterize the ray by world Z.
    private record Box(double x0, double x1, double y0, double y1, double z0, double z1) {
        boolean blocks(double x, double y) {
            if (x < x0 || x > x1) return false;
            double start = Math.max(17 + z0, 15.002 + (y0 - y) / .01);
            double end = Math.min(17 + z1, 15.002 + (y1 - y) / .01);
            return start < end;
        }
    }

    private static boolean reference(int code, double x, double y) {
        var lower = new Box(0, 1, 0, .5, 0, 1);
        var post = new Box(.375, .625, 0, 1, .375, .625);
        return switch (code) {
            case 0 -> new Box(0, 1, 0, 1, 0, 1).blocks(x, y);
            case 32 -> lower.blocks(x, y);
            case 48 -> new Box(0, 1, .5, 1, 0, 1).blocks(x, y);
            case 42 -> lower.blocks(x, y) || new Box(.5, 1, .5, 1, 0, 1).blocks(x, y);
            case 40 -> lower.blocks(x, y) || new Box(.5, 1, .5, 1, .5, 1).blocks(x, y);
            case 16, 17, 18 -> {
                double left = code == 18 ? .5 : 0, right = code == 17 ? .5 : 1;
                yield post.blocks(x, y) || new Box(left, right, .375, .5625, .4375, .5625).blocks(x, y)
                        || new Box(left, right, .75, .9375, .4375, .5625).blocks(x, y);
            }
            case 1 -> true;
            case 2 -> false;
            default -> throw new AssertionError(code);
        };
    }

    private static void checkDetails(VulkanRenderer renderer, int chunk) {
        // An opaque white sprite and a transparent white sprite. The displayed quad samples white.
        LegacyGL.glEnable(GL_TEXTURE_2D);
        LegacyGL.glBindTexture(GL_TEXTURE_2D, LegacyGL.glGenTextures());
        LegacyGL.glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, 4, 1, 0, GL_BGRA,
                GL_UNSIGNED_INT_8_8_8_8_REV, IntBuffer.wrap(new int[]{-1, -1, 0xffffff, -1}));
        float[] leaves = {.25f, .1f, .4f, .9f, .54f, .1f, .7f, .9f, 0, 0, 0, 0, 0, 0, 0, 0};
        // The ray enters z=17 at y + .020 and exits at y + .030.
        record Sample(int shape, float x, float y, boolean blocked) {}
        Sample[] cases = {
                new Sample(0, 8.5f, 8.5f, true),
                new Sample(32, 8.25f, 8.25f, true), new Sample(32, 8.25f, 8.75f, false),
                new Sample(48, 8.25f, 8.25f, false), new Sample(48, 8.25f, 8.75f, true),
                new Sample(42, 8.25f, 8.75f, false), new Sample(42, 8.75f, 8.75f, true),
                new Sample(40, 8.75f, 8.75f, true), new Sample(40, 8.25f, 8.75f, false),
                new Sample(16, 8.5f, 8.25f, true), new Sample(16, 8.25f, 8.25f, false),
                new Sample(17, 8.25f, 8.45f, true), new Sample(18, 8.25f, 8.45f, false),
                new Sample(48, 8.25f, 8.475f, true), // crosses midplane inside the cell
                new Sample(48, 8.25f, 8.45f, false),
                new Sample(1, 8.5f, 8.5f, true), new Sample(2, 8.5f, 8.5f, false)
        };
        // Keep the whole reconstruction footprint on one side of the tested boundary.
        LegacyGL.glMatrixMode(GL_PROJECTION);
        LegacyGL.glLoadIdentity();
        LegacyGL.glScalef(1, 16, 1);
        LegacyGL.glMatrixMode(GL_MODELVIEW);
        for (int i = 0; i < cases.length; i++) {
            var sample = cases[i];
            if (reference(sample.shape, sample.x - 8, sample.y - 8) != sample.blocked)
                throw new AssertionError("CPU geometry mismatch for " + sample);
            LegacyGL.glLoadIdentity();
            try (var scope = Display.beginTerrainLighting()) {
                var grid = scope.voxels(sample.x, sample.y, 15.5, true);
                if (COMPUTE) grid.compute(false);
                grid.sun(0, .01f, 1, .6f);
                grid.details(leaves, new float[16]);
                grid.put(0, 0, 0, detail(8, 8, 14, 0));
                var blocker = detail(8, 8, 1, sample.shape);
                grid.put(0, 0, 1, blocker);
                geometry(grid, blocker);
                LegacyGL.glTranslatef(0, 0, -.5f);
                LegacyGL.glCallList(chunk);
            }
            checkColor(renderer.captureFrame(), 100 + i, 4, sample.blocked ? 0xb38c79 : 0xffffff);
            if (COMPUTE && !renderer.traced()) throw new AssertionError("Missing compute dispatch for " + sample);
            if (NATIVE && !renderer.tracedNative()) throw new AssertionError("Missing native dispatch for " + sample);
        }

        LegacyGL.glMatrixMode(GL_PROJECTION);
        LegacyGL.glLoadIdentity();
        LegacyGL.glMatrixMode(GL_MODELVIEW);
        int[] light = new int[256];
        java.util.Arrays.fill(light, -1);
        light[0] = 0xff000000;
        LegacyGL.glActiveTexture(GL_TEXTURE1);
        LegacyGL.glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, 16, 16, 0, GL_BGRA,
                GL_UNSIGNED_INT_8_8_8_8_REV, IntBuffer.wrap(light));
        LegacyGL.glMatrixMode(GL_TEXTURE);
        LegacyGL.glLoadIdentity();
        LegacyGL.glTranslatef(8.5f / 16, .5f / 16, 0);
        LegacyGL.glMatrixMode(GL_MODELVIEW);
        LegacyGL.glActiveTexture(GL_TEXTURE0);
        for (int i = 0; i < 8; i++) {
            LegacyGL.glLoadIdentity();
            try (var scope = Display.beginTerrainLighting()) {
                var grid = scope.voxels(8.5, 8.5, 15.5, true);
                if (COMPUTE) grid.compute(false);
                grid.sun(0, 1, 0, 0);
                float[] lights = {8.5f, 8.5f, 19.5f, 14, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0};
                if (i == 2) lights[3] = 0; // removed
                if (i == 4) lights[2] = 16.5f; // blocker behind light
                if (i == 5) lights[1] = 6.5f; // downward
                if (i == 6) lights[2] = 30; // outside range
                if (i == 7) System.arraycopy(new float[]{8.5f, 8.5f, 16.5f, 14}, 0, lights, 4, 4);
                grid.details(leaves, lights);
                grid.put(0, 0, 1, switch (i) {
                    case 1 -> new int[1152];
                    case 3 -> null;
                    case 5 -> detail(8, 7, 1, 0);
                    default -> detail(8, 8, 1, 0);
                });
                LegacyGL.glTranslatef(0, 0, -.5f);
                LegacyGL.glCallList(chunk);
            }
            int expected = switch (i) {
                case 0, 5 -> 0x595959;
                case 7 -> 0xbababa; // one of two lights blocked, weight 7.5 / (7.5 + 10.5)
                default -> 0xffffff;
            };
            checkColor(renderer.captureFrame(), 200 + i, 4, expected);
            if (COMPUTE && !renderer.traced()) throw new AssertionError("Missing torch compute dispatch");
        }
    }

    private static void checkSplitPass(VulkanRenderer renderer, int chunk, int other) {
        LegacyGL.glLoadIdentity();
        try (var scope = Display.beginTerrainLighting()) {
            var grid = scope.voxels(8.5, 8.5, 15.5, true);
            grid.compute(false);
            grid.sun(0, 1, 0, 0);
            grid.details(new float[16], new float[]{8.5f, 8.5f, 19.5f, 14, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0});
            LegacyGL.glTranslatef(0, 0, -.5f);
            LegacyGL.glCallList(chunk);
            draw(other, 6);
            LegacyGL.glLoadIdentity();
            LegacyGL.glTranslatef(-2f / 9, 0, -.5f);
            LegacyGL.glCallList(chunk);
        }
        var capture = renderer.captureFrame();
        if (renderer.traced()) throw new AssertionError("Split terrain used a partial G-buffer");
        checkColor(capture, 400, 4, 0x595959);
        checkColor(capture, 400, 6, 0xffffff);
    }

    private static void checkWater(VulkanRenderer renderer, int chunk) {
        // A white receiver and a red brick sprite. Only the water quad is drawn.
        LegacyGL.glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, 4, 1, 0, GL_BGRA,
                GL_UNSIGNED_INT_8_8_8_8_REV, IntBuffer.wrap(new int[]{-1, 0xffff0000, 0xffff0000, -1}));
        LegacyGL.glActiveTexture(GL_TEXTURE1);
        LegacyGL.glMatrixMode(GL_TEXTURE);
        LegacyGL.glLoadIdentity();
        LegacyGL.glTranslatef(8.5f / 16, 15.5f / 16, 0);
        LegacyGL.glMatrixMode(GL_MODELVIEW);
        LegacyGL.glActiveTexture(GL_TEXTURE0);
        LegacyGL.glEnable(GL_BLEND);
        LegacyGL.glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
        int minWave = 255, maxWave = 0, firstWave = 0;
        for (int i = 0; i < (QUALITY ? 31 : 13); i++) {
            // Shift the entire test scene by a multiple of the spatial period into negative coordinates.
            int sx = i == 30 ? -1_500_000 : 0;
            LegacyGL.glLoadIdentity();
            LegacyGL.glRotatef((float) Math.toDegrees(Math.asin(.2)), 1, 0, 0);
            try (var scope = Display.beginTerrainLighting()) {
                var grid = scope.voxels(8.5 + 16.0 * sx, 8.95, 1.5, true);
                grid.compute(false);
                grid.sun(0, 1, 0, .6f);
                float[] palette = new float[64];
                palette[0] = palette[1] = i == 5 ? .05f : -.1f;
                palette[2] = palette[3] = .1f;
                palette[4] = palette[5] = .4f;
                palette[6] = palette[7] = .6f;
                palette[62] = .8f;
                palette[63] = i < 13 ? -1 : i == 30 ? 0 : (i - 13) / 16f;
                if (i != 7) grid.reflections(palette);
                int[] surface = detail(8, 8, 1, i == 4 ? 0 : 5);
                java.util.Arrays.fill(surface, 0, 128, 0);
                grid.put(sx, 0, 0, surface);
                int[] behind = switch (i) {
                    case 1, 2 -> new int[1152];
                    case 3 -> null;
                    case 10, 12 -> detail(8, 9, 14, 48); // clear under an upper slab
                    case 11 -> detail(8, 9, 14, 32);     // lower slab blocks the ray
                    default -> detail(8, 9, 14, 65);
                };
                int[] far = i == 2 ? null : new int[1152];
                grid.put(sx, 0, -1, behind);
                grid.put(sx, 0, -2, far);
                if (NATIVE) {
                    // Ensure an opaque pass and a nonempty TLAS even when the reflected wall is absent.
                    int[] anchor = detail(0, 0, 0, 0);
                    grid.put(1, 0, 0, anchor);
                    var scene = new SectionSurface();
                    scene.detailed(1, 0, 0, anchor);
                    scene.detailed(0, 0, 0, surface);
                    scene.detailed(0, 0, -1, behind);
                    scene.detailed(0, 0, -2, far);
                    publish(grid, scene);
                    LegacyGL.glPushMatrix();
                    LegacyGL.glTranslatef(3, 0, 0);
                    LegacyGL.glCallList(chunk);
                    LegacyGL.glPopMatrix();
                }
            }
            try (var scope = Display.beginTerrainLighting()) {
                if (i == 8) LegacyGL.glTranslatef(0, 0, .01f); // mismatched camera
                scope.water();
                LegacyGL.glPushMatrix();
                LegacyGL.glTranslatef(0, -.1f, -.489898f);
                if (i != 6) LegacyGL.glRotatef(-90, 1, 0, 0);
                LegacyGL.glCallList(chunk);
                LegacyGL.glPopMatrix();
                if (i == 12) {
                    // This quad wins the depth-free Metal position pass but loses the real depth test.
                    // Its ray intersects the upper slab. The visible layer must still reflect sky.
                    LegacyGL.glTranslatef(0, -.05f, -.244949f);
                    LegacyGL.glRotatef(-90, 1, 0, 0);
                    LegacyGL.glCallList(chunk);
                }
            }
            // Reflectance at cos(theta)=.2 is .362. A miss reflects blue sky.
            int expected = switch (i) {
                case 0, 9, 11 -> 0xeda3a3;
                case 1, 10, 12 -> 0xa3a3ed;
                default -> 0xffffff;
            };
            var water = renderer.captureFrame();
            if (i < 13) checkColor(water, 500 + i, 4, expected);
            else {
                int g = channel(water, 1);
                minWave = Math.min(minWave, g);
                maxWave = Math.max(maxWave, g);
                if (i == 13) firstWave = g;
                if (i >= 29 && (Math.abs(firstWave - g) > 1 || maxWave - minWave < 4))
                    throw new AssertionError("Missing or discontinuous waves " + minWave + ".." + maxWave);
                if (i == 29) System.out.println("Water reflection green channel " + minWave + ".." + maxWave);
            }
            if (NATIVE && renderer.nativeWater() != (i != 4 && i != 7 && i != 8))
                throw new AssertionError("Unexpected native water path at " + i);
        }
        LegacyGL.glDisable(GL_BLEND);
    }

    private static int[] bounceWall(int code) {
        int[] page = new int[1152];
        for (int y = 0; y < 16; y++)
            for (int x = 0; x < 16; x++) {
                int bit = x + 16 * (1 + 16 * y);
                page[bit >> 5] |= 1 << (bit & 31);
                page[128 + (bit >> 2)] |= code << (8 * (bit & 3));
            }
        return page;
    }

    // A gray receiver at Z=15 looks toward an undrawn wall at Z=17.
    // All lightmap entries are equal, so direct shadows cannot change its color.
    private static void checkBounce(VulkanRenderer renderer, int chunk) {
        LegacyGL.glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, 4, 1, 0, GL_BGRA,
                GL_UNSIGNED_INT_8_8_8_8_REV, IntBuffer.wrap(new int[]{-1, 0xffff0000, 0xff0000ff, -1}));
        LegacyGL.glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
        LegacyGL.glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
        LegacyGL.glActiveTexture(GL_TEXTURE1);
        int[] light = new int[256];
        java.util.Arrays.fill(light, 0xff404040);
        LegacyGL.glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, 16, 16, 0, GL_BGRA,
                GL_UNSIGNED_INT_8_8_8_8_REV, IntBuffer.wrap(light));
        LegacyGL.glActiveTexture(GL_TEXTURE0);
        float[] palette = new float[64];
        palette[4] = .32f;
        palette[6] = .42f;
        palette[8] = .58f;
        palette[10] = .68f;
        palette[7] = palette[11] = 1;
        int[] red = bounceWall(65), blue = bounceWall(66), empty = new int[1152];
        int[] receiver = detail(8, 8, 14, 0);
        int[] roof = new int[1152];
        java.util.Arrays.fill(roof, 0, 8, -1); // solid horizontal layer at Y=16
        for (int i = 0; i < 60; i++) {
            LegacyGL.glLoadIdentity();
            try (var scope = Display.beginTerrainLighting()) {
                var grid = scope.voxels(8.5, 8.5, 15.5, true);
                grid.compute(i == 0);
                grid.reflections(palette);
                grid.sun(0, 1, i == 51 ? 1 : -1, (i >= 34 && i <= 51) || i >= 54 ? .6f : 0);
                float[] lights = new float[16];
                if (i < 34 || i == 53) {
                    lights[0] = lights[1] = 8.5f;
                    lights[2] = i == 53 ? 18.5f : 15.75f;
                    lights[3] = 14;
                }
                grid.details(new float[16], lights);
                grid.put(0, 0, 0, receiver);
                int[] wall = i == 32 ? null : i == 33 ? empty : i < 16 ? red : blue;
                grid.put(0, 0, 1, wall);
                if (NATIVE) {
                    var scene = new SectionSurface();
                    scene.detailed(0, 0, 0, receiver);
                    scene.detailed(0, 0, 1, wall);
                    if (i >= 55) for (int z = -1; z <= 1; z++) scene.detailed(0, 1, z, roof);
                    publish(grid, scene);
                }
                // Along -Z,+Y the sunlight ray leaves the wall through known sky.
                for (int y = 1; y <= 2; y++)
                    for (int z = -1; z <= 1; z++)
                        grid.put(0, y, z, i >= 55 && y == 1 ? roof : empty);
                grid.put(0, 0, -1, empty);
                // Two compatible consecutive draws exercise the indirect path when batching is enabled.
                LegacyGL.glTranslatef(-4f / 9, 0, -.5f);
                LegacyGL.glCallList(chunk);
                LegacyGL.glTranslatef(4f / 9, 0, 0);
                LegacyGL.glCallList(chunk);
            }
            var capture = renderer.captureFrame();
            if (!renderer.traced()) throw new AssertionError("Missing GI dispatch");
            if (NATIVE && renderer.nativeBounce() != (i != 52))
                throw new AssertionError("Unexpected native bounce path at " + i);
            if (i == 15 || i == 31 || i == 50) {
                if (!renderer.reusedHistory()) throw new AssertionError("Missing GI history");
                int offset = (capture.height() / 2 * capture.width() + capture.width() / 2) * 4;
                int r = capture.pixels()[offset + (capture.bgra() ? 2 : 0)] & 255;
                int g = capture.pixels()[offset + 1] & 255;
                int b = capture.pixels()[offset + (capture.bgra() ? 0 : 2)] & 255;
                int gain = i == 15 ? r - g : b - g;
                int leak = i == 15 ? b - g : r - g;
                if (gain < 9 || Math.abs(leak) > 2)
                    throw new AssertionError("Indirect color at " + i + " RGB " + r + "," + g + "," + b);
            }
            if ((i == 16 || i == 32 || i == 34 || i == 51 || i == 55) && renderer.reusedHistory())
                throw new AssertionError("Stale GI history at " + i);
            if (i == 32 || i == 33 || i == 51 || i == 52 || i == 53 || i >= 55) {
                checkColor(capture, 600 + i, 2, 0x404040);
                checkColor(capture, 600 + i, 4, 0x404040);
            }
        }
    }

    private static void checkColor(VulkanRenderer.Capture capture, int frame, int column, int expected) {
        int x = (2 * column + 1) * capture.width() / 18;
        int offset = (capture.height() / 2 * capture.width() + x) * 4;
        for (int i = 0; i < 3; i++) {
            int actual = capture.pixels()[offset + (capture.bgra() ? 2 - i : i)] & 255;
            int linear = expected >> (16 - 8 * i) & 255;
            int srgb = (int) Math.round(255 * (1.055 * Math.pow(linear / 255.0, 1 / 2.4) - .055));
            if (Math.min(Math.abs(actual - linear), Math.abs(actual - srgb)) > 3)
                throw new AssertionError("Grid frame " + frame + " column " + column + " channel " + i
                        + " got " + actual + ", expected " + linear + " or " + srgb);
        }
    }

    private static int compile(boolean chunk) {
        int id = LegacyGL.glGenLists(1);
        if (chunk) Display.beginChunkList(id, GL_COMPILE);
        else LegacyGL.glNewList(id, GL_COMPILE);
        LegacyGL.glEnableClientState(GL_VERTEX_ARRAY);
        LegacyGL.glVertexPointer(3, 0, FloatBuffer.wrap(new float[]{
                -.1f,-.8f,0, .1f,-.8f,0, .1f,.8f,0, -.1f,.8f,0}));
        LegacyGL.glEnableClientState(GL_COLOR_ARRAY);
        LegacyGL.glColorPointer(4, true, 0, ByteBuffer.allocate(16).putLong(-1).putLong(-1).flip());
        LegacyGL.glClientActiveTexture(GL_TEXTURE1);
        LegacyGL.glEnableClientState(GL_TEXTURE_COORD_ARRAY);
        LegacyGL.glTexCoordPointer(2, 0, ShortBuffer.allocate(8));
        LegacyGL.glClientActiveTexture(GL_TEXTURE0);
        LegacyGL.glDrawArrays(GL_QUADS, 0, 4);
        LegacyGL.glEndList();
        return id;
    }

    private static void draw(int id, int column) {
        LegacyGL.glLoadIdentity();
        LegacyGL.glTranslatef((column - 4) * 2f / 9, 0, 0);
        LegacyGL.glCallList(id);
    }

    private static void check(VulkanRenderer.Capture capture) {
        for (int i = 0; i < 9; i++) {
            int x = (2 * i + 1) * capture.width() / 18;
            int offset = (capture.height() / 2 * capture.width() + x) * 4;
            int r = capture.pixels()[offset + (capture.bgra() ? 2 : 0)] & 255;
            int g = capture.pixels()[offset + 1] & 255;
            int b = capture.pixels()[offset + (capture.bgra() ? 0 : 2)] & 255;
            boolean cyan = i == 1 || i == 2 || i == 4;
            // Swapchains can be linear or sRGB. Both encode the tinted red below 140.
            if (g < 250 || b < 250 || (cyan ? r < 45 || r > 140 : r < 250))
                throw new AssertionError("Unexpected RGB at column " + i + ": " + r + "," + g + "," + b);
        }
    }
}
