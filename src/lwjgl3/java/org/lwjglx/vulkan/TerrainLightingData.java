package org.lwjglx.vulkan;

import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.lwjglx.graphics.TerrainLightingScope.Instance;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

/** Render-thread mirror. Unchanged pages retain their versions across frames and swapchain rebuilds. */
final class TerrainLightingData {
    private static final AtomicLong IDS = new AtomicLong();
    long sessionId = IDS.incrementAndGet();

    void reload() {
        sessionId = IDS.incrementAndGet();
        clearGeometry();
    }

    void clearGeometry() {
        instances = lastGeometry = null;
        lastPositions = null;
        lastTranslations = null;
        solidInstances = 0;
    }

    static final int SLOTS = 512;
    private static final int HEADER = 112, STRIDE = 4 + 128;
    static final int PALETTE_BYTES = 16 * 16;
    static final int BYTES = HEADER + 128 + SLOTS * (STRIDE + 1024) * 4 + PALETTE_BYTES;
    final boolean detailed;
    final int headerSize, stride, bytes;
    private final float[] detail;
    final long[] versions = new long[SLOTS];
    final int[] pages;
    private final BitSet waterPages = VulkanContext.NATIVE_WATER ? new BitSet(SLOTS) : null;
    List<Instance> instances;
    int solidInstances;
    private float[][] lastPositions;
    private int[] lastTranslations;
    private List<Instance> lastGeometry;

    void geometry(float[][] positions, int[] translations, int solids) {
        if (positions != lastPositions || translations != lastTranslations) {
            var parts = new ArrayList<Instance>(positions.length);
            for (int i = 0; i < positions.length; i++) {
                if (positions[i].length == 0 || positions[i].length % 9 != 0)
                    throw new IllegalArgumentException("Expected nonempty triangle list");
                parts.add(new Instance(positions[i],
                        translations[3*i], translations[3*i+1], translations[3*i+2]));
            }
            lastPositions = positions;
            lastTranslations = translations;
            lastGeometry = List.copyOf(parts);
        }
        instances = lastGeometry;
        solidInstances = solids;
    }

    boolean compute, reset, reflections;
    float[] palette;
    long revision;
    final Matrix4f clip = new Matrix4f();
    final Matrix4f inverse = new Matrix4f();
    final Vector4f sun = new Vector4f();
    double x, y, z;

    int bufferSize() { return bytes + (palette != null || (VulkanContext.GI && detailed) ? PALETTE_BYTES : 0); }

    boolean indirect() {
        // The first light follows four leaf UV rectangles. Its W component is zero for an empty list.
        return VulkanContext.GI && reflections && (sun.w > 0 || detail[16 + 3] > 0);
    }

    void reflections(float[] colors) {
        if (!compute || colors.length != PALETTE_BYTES / 4)
            throw new IllegalArgumentException("Expected compute view and 16 reflection vectors");
        if (palette == null) palette = new float[colors.length];
        // Allow smooth weather changes but reject abrupt sky changes in quality mode.
        // The water clock is independent of diffuse history.
        boolean skyChanged = VulkanContext.QUALITY && (Math.abs(colors[60] - palette[60]) > .06f
                || Math.abs(colors[61] - palette[61]) > .06f || Math.abs(colors[62] - palette[62]) > .06f);
        if (VulkanContext.GI && (skyChanged || !Arrays.equals(colors, 0, 60, palette, 0, 60))) revision++;
        System.arraycopy(colors, 0, palette, 0, colors.length);
        reflections = true;
    }

    TerrainLightingData(boolean detailed) {
        this.detailed = detailed;
        detail = detailed ? new float[32] : null;
        headerSize = HEADER + (detailed ? 128 : 0);
        stride = STRIDE + (detailed ? 1024 : 0);
        pages = new int[SLOTS * stride];
        bytes = headerSize + pages.length * 4;
    }

    void details(float[] leafUV, float[] lights) {
        if (!detailed || leafUV.length != 16 || lights.length != 16)
            throw new IllegalArgumentException("Expected four leaf rectangles and four lights in detailed mode");
        System.arraycopy(leafUV, 0, detail, 0, 16);
        System.arraycopy(lights, 0, detail, 16, 16);
    }

    boolean begin(Matrix4f view, double x, double y, double z) {
        instances = null;
        solidInstances = 0;
        compute = reset = reflections = false;
        sun.set(0, 0, 0, -1);
        if (detailed) Arrays.fill(detail, 0);
        this.x = x;
        this.y = y;
        this.z = z;
        return view.invert(inverse).isFinite();
    }

    boolean sameLights(float[] last) {
        return Arrays.equals(detail, last);
    }

    void copyLights(float[] last) {
        System.arraycopy(detail, 0, last, 0, detail.length);
    }

    void header(ByteBuffer out) {
        inverse.get(0, out);
        coordinate(out, 0, x);
        coordinate(out, 4, y);
        coordinate(out, 8, z);
        out.putInt(76, indirect() ? 1 : 0).putFloat(92, solidInstances);
        sun.get(96, out);
        if (detailed) out.asFloatBuffer().put(HEADER / 4, detail, 0, detail.length);
    }

    private static void coordinate(ByteBuffer out, int offset, double value) {
        int section = (int) Math.floor(value / 16);
        out.putInt(64 + offset, section).putFloat(80 + offset, (float) (value - section * 16.0));
    }

    // One conservative height per two Z rows. A nibble of 15 covers both 15 and 16.
    // Reserve the all-zero label for unknown. Empty pages overestimate one band by one block.
    private static int label(int[] words) {
        if (words == null) return 0;
        int bounds = 0;
        for (int band = 0; band < 8; band++) {
            for (int y = 15; y >= 0; y--) {
                if (words[y * 8 + band] == 0) continue;
                bounds |= Math.min(y + 1, 15) << (4 * band);
                break;
            }
        }
        return bounds == 0 ? 1 : bounds;
    }

    // Translucent terrain can be glass, ice or distant water. Avoid replaying the
    // entire pass into a full-resolution Metal texture when there is no nearby water.
    private static boolean hasWater(int[] words) {
        if (words == null) return false;
        for (int i = 128; i < words.length; i++) {
            int codes = words[i] ^ 0x05050505; // VoxelShape.WATER in any of the four bytes
            if (((codes - 0x01010101) & ~codes & 0x80808080) != 0) return true;
        }
        return false;
    }

    boolean nearbyWater() {
        if (waterPages == null) return false;
        double ex = x + inverse.m30(), ey = y + inverse.m31(), ez = z + inverse.m32();
        for (int i = waterPages.nextSetBit(0); i >= 0; i = waterPages.nextSetBit(i + 1)) {
            int offset = i * stride;
            double dx = Math.max(0, Math.abs(ex - (pages[offset] * 16.0 + 8)) - 8);
            double dy = Math.max(0, Math.abs(ey - (pages[offset+1] * 16.0 + 8)) - 8);
            double dz = Math.max(0, Math.abs(ez - (pages[offset+2] * 16.0 + 8)) - 8);
            if (dx * dx + dy * dy + dz * dz <= 25 * 25) return true;
        }
        return false;
    }

    void put(int sx, int sy, int sz, int[] words) {
        if (words != null && words.length != stride - 4) throw new IllegalArgumentException("Unexpected voxel page size");
        int slot = (sx & 7) | (sz & 7) << 3 | (sy & 7) << 6;
        int offset = slot * stride;
        int bounds = label(words);
        if (pages[offset] == sx && pages[offset + 1] == sy && pages[offset + 2] == sz
                && pages[offset + 3] == bounds && (words == null
                || Arrays.equals(pages, offset + 4, offset + stride, words, 0, words.length))) return;
        if (waterPages != null) waterPages.set(slot, hasWater(words));
        pages[offset] = sx;
        pages[offset + 1] = sy;
        pages[offset + 2] = sz;
        pages[offset + 3] = bounds;
        if (words != null) System.arraycopy(words, 0, pages, offset + 4, words.length);
        versions[slot]++;
        revision++;
    }
}
