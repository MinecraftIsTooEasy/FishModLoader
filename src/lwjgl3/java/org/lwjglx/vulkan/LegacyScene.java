package org.lwjglx.vulkan;

import org.joml.Matrix4f;
import org.joml.Matrix4fStack;
import org.joml.Vector4f;
import org.lwjglx.graphics.FrameMetrics;
import org.lwjglx.graphics.TerrainLightingScope;

import java.util.*;

import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.vulkan.VK14.*;

/** Render-thread state. A display list keeps geometry and ordered operations, never the camera. */
final class LegacyScene implements AutoCloseable {
    record View(int x, int y, int width, int height) {}
    record Scissor(View box, View clip) {
        // Legacy GUIs use SDL window coordinates. Scale both edges before flipping Y for Vulkan.
        static Scissor window(View box, int w, int h, int fw, int fh) {
            double sx = (double) fw / w, sy = (double) fh / h;
            int left = Math.clamp(Math.round(box.x * sx), 0, fw);
            int right = Math.clamp(Math.round(((long) box.x + box.width) * sx), 0, fw);
            int bottom = Math.clamp(Math.round(box.y * sy), 0, fh);
            int top = Math.clamp(Math.round(((long) box.y + box.height) * sy), 0, fh);
            return new Scissor(box, new View(left, fh - top, right - left, top - bottom));
        }
    }
    record Blend(int source, int destination, int sourceAlpha, int destinationAlpha) {
        static final Blend REPLACE = new Blend(GL_ONE, GL_ZERO, GL_ONE, GL_ZERO);
        static final Blend ALPHA = new Blend(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA, GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
    }
    record Style(int topology, Blend blend, int colorMask, boolean selection,
                 int depth, boolean writeDepth, int cull, boolean bias) {}
    record Draw(Mesh mesh, Style style, View view, View clip, Matrix4f mvp, Vector4f color, float alpha, long descriptor,
                long lightmap, int index, float factor, float units, float lineWidth, int terrainPass) {}
    private static final class DisplayList {
        final List<Runnable> commands = new ArrayList<>();
        final List<Mesh> meshes = new ArrayList<>();
        boolean chunk;
    }

    static final class Mesh {
        final int mode, count;
        final boolean colored, normals, light;
        final boolean compiled, chunk;
        byte[] dynamic;
        UploadBuffer fixed;
        UploadBuffer indices;
        long indexOffset;
        TerrainPages.Page page;
        int offset, reserved;

        Mesh(UploadBuffer vertices, UploadBuffer indices, int count, long indexOffset, boolean normals) {
            this.mode = GL_TRIANGLES;
            this.count = count;
            this.fixed = vertices;
            this.indices = indices;
            this.indexOffset = indexOffset;
            this.normals = normals;
            colored = light = true;
            compiled = chunk = false;
        }

        Mesh(LegacyScene scene, int mode, byte[] vertices, boolean colored) {
            this.mode = mode;
            this.colored = colored;
            normals = scene.arrays.normalEnabled;
            light = scene.arrays.lightEnabled;
            count = vertices.length / VertexArrays.STRIDE;
            dynamic = vertices;
            compiled = scene.recording != null;
            chunk = compiled && scene.recording.chunk;
            if (compiled) scene.recording.meshes.add(this);
        }

        // WorldRenderer compiles invisible chunks and occlusion boxes. Allocate only on first replay.
        void prepare(LegacyScene scene) {
            if (!compiled || fixed != null) return;
            long start = FrameMetrics.DETAIL && chunk ? System.nanoTime() : 0;
            if (scene.pages == null || !chunk || mode != GL_QUADS || !colored || !light
                    || !scene.pages.upload(scene.vk, this)) {
                fixed = new UploadBuffer(scene.vk, dynamic.length, VK_BUFFER_USAGE_VERTEX_BUFFER_BIT);
                fixed.data.put(dynamic);
                fixed.flush(dynamic.length);
            }
            scene.uploads++;
            if (FrameMetrics.ENABLED && chunk) {
                if (FrameMetrics.DETAIL) {
                    FrameMetrics.upload += System.nanoTime() - start;
                    FrameMetrics.uploads++;
                    FrameMetrics.uploadedBytes += dynamic.length;
                }
                FrameMetrics.chunkUploads++;
                FrameMetrics.liveChunks++;
                FrameMetrics.chunkBytes += dynamic.length;
            }
            dynamic = null;
        }
    }

    interface Transfer {
        void record(org.lwjgl.vulkan.VkCommandBuffer cmd, long source, int width, int height);
    }

    interface FrameCopy extends Transfer {}

    final Map<Integer, List<Transfer>> transfers = new LinkedHashMap<>();
    final LegacyTextures textures;
    final VulkanContext vk;
    final TerrainPages pages;
    private final int stride;
    final WorldState world = new WorldState();
    final BitSet depthClears = new BitSet();
    java.nio.ByteBuffer uniforms = org.lwjgl.BufferUtils.createByteBuffer(1024 * WorldState.STRIDE);
    VertexArrays arrays = new VertexArrays();
    final LegacyBuffers buffers = new LegacyBuffers();
    final Matrix4fStack model = new Matrix4fStack(64), projection = new Matrix4fStack(16);
    final Matrix4fStack[] texture = {new Matrix4fStack(16), new Matrix4fStack(16)};
    final Vector4f color = new Vector4f(1), clear = new Vector4f();
    final Set<Integer> enabled = new HashSet<>();
    final List<Draw> draws = new ArrayList<>();
    final List<Runnable> retired = new ArrayList<>();
    private final Map<Integer, DisplayList> lists = new HashMap<>();
    private DisplayList recording;
    private int recordingId, nextList = 1, depth;
    private long recordingStart;
    private int replayCount;
    int uploads, mode = GL_MODELVIEW, unit, mask = 15;
    Blend blend = Blend.REPLACE;
    float alpha;
    View view;
    Scissor scissor;

    final VulkanRenderer renderer;
    boolean presented, depthMask = true;
    int depthFunc = GL_LESS, cull = GL_BACK, shading = GL_SMOOTH;
    final java.nio.ByteBuffer glyph = java.nio.ByteBuffer.allocate(VertexArrays.STRIDE * 4)
            .order(java.nio.ByteOrder.nativeOrder());
    float u, v;

    LegacyScene(VulkanContext vk, VulkanRenderer renderer) {
        this.renderer = renderer;
        this.vk = vk;
        pages = vk.maxBatch > 1 ? new TerrainPages() : null;
        stride = WorldState.STRIDE + (pages == null ? 0 : 64);
        try { textures = new LegacyTextures(this); }
        catch (Throwable failure) {
            retired.forEach(Runnable::run);
            throw failure;
        }
    }

    void transfer(Transfer transfer) {
        transfers.computeIfAbsent(draws.size(), key -> new ArrayList<>()).add(transfer);
    }

    private int nextTerrainPass;
    private TerrainScope terrain;
    TerrainLightingData grid;
    static final int WATER_PASS = -1;
    int gridPass;
    private boolean gridDisabled;

    void disableGrid(String reason) {
        if (!gridDisabled) System.err.println("FishLoader voxel grid disabled: " + reason);
        gridDisabled = true;
        gridPass = 0;
    }

    private final class TerrainScope implements TerrainLightingScope, TerrainLightingScope.Voxels {
        final TerrainScope previous = terrain;
        int pass = previous == null ? ++nextTerrainPass : 0;

        @Override public Voxels voxels(double x, double y, double z, boolean detailed) {
            if (terrain != this || pass != 1 || gridPass != 0) {
                pass = 0;
                return null;
            }
            if (!vk.supportsGrid) disableGrid("insufficient storage buffer limits");
            if (!gridDisabled) {
                if (grid == null || grid.detailed != detailed) grid = new TerrainLightingData(detailed);
                if (grid.begin(model, x, y, z)) {
                    gridPass = pass;
                    return this;
                }
            }
            pass = 0;
            return null;
        }

        @Override public void reflections(float[] palette) {
            requireActive();
            grid.reflections(palette);
        }

        @Override public void water() {
            boolean sameView = terrain == this && previous == null && pass > gridPass && gridPass != 0 && grid.reflections
                    && projection.mul(model, new Matrix4f()).equals(grid.clip, 1e-5f);
            pass = sameView ? WATER_PASS : 0;
        }

        @Override public long sessionId() { return grid.sessionId; }

        private void requireActive() {
            if (terrain != this || pass == 0 || pass != gridPass || !renderer.isCurrent())
                throw new IllegalStateException("Voxel update outside active terrain scope");
        }

        @Override public void sun(float x, float y, float z, float strength) {
            requireActive();
            if (!(y > 0) || !Float.isFinite(x + y + z) || !(strength >= 0 && strength <= 1))
                throw new IllegalArgumentException("Invalid directional light");
            grid.sun.set(x, y, z, 0).normalize().w = strength;
        }

        @Override public boolean wantsGeometry() {
            requireActive();
            return vk.nativeRays && grid.detailed;
        }

        @Override public void geometry(float[][] positions, int[] translations, int solidInstances) {
            requireActive();
            if (!grid.compute || solidInstances < 0 || solidInstances > positions.length
                    || positions.length > 512 || translations.length != positions.length * 3)
                throw new IllegalArgumentException("Invalid terrain geometry");
            grid.geometry(positions, translations, solidInstances);
        }

        @Override public void compute(boolean reset) {
            requireActive();
            if (!grid.detailed) throw new IllegalStateException("Compute requires shape data");
            grid.compute = true;
            grid.reset = reset;
            projection.mul(model, grid.clip);
        }

        @Override public void details(float[] leafUV, float[] lights) {
            requireActive();
            grid.details(leafUV, lights);
        }

        @Override public void put(int sx, int sy, int sz, int[] words) {
            requireActive();
            grid.put(sx, sy, sz, words);
        }

        @Override public void close() {
            if (terrain == this) terrain = previous;
        }
    }

    TerrainLightingScope beginTerrainLighting() {
        terrain = new TerrainScope();
        return terrain;
    }

    void finishFrame() {
        terrain = null;
        nextTerrainPass = 0;
        if (gridPass == 0 && grid != null) grid.clearGeometry();
        gridPass = 0;
        draws.clear();
        depthClears.clear();
        uniforms.clear();
        // Preserve pending texture uploads while presentation is suspended.
        if (!transfers.isEmpty()) {
            var pending = new ArrayList<Transfer>();
            transfers.values().forEach(pending::addAll);
            transfers.clear();
            pending.removeIf(transfer -> transfer instanceof FrameCopy);
            if (!pending.isEmpty()) transfers.put(0, pending);
        }
    }

    Matrix4fStack matrix() {
        return switch (mode) {
            case GL_MODELVIEW -> model;
            case GL_PROJECTION -> projection;
            case GL_TEXTURE -> texture[unit];
            default -> throw new IllegalStateException("Unknown matrix mode " + mode);
        };
    }

    boolean isRecording() { return recording != null; }

    void command(Runnable operation) {
        if (recording == null) operation.run();
        else recording.commands.add(operation);
    }

    void vertices(int primitive, byte[] bytes, boolean colored) {
        if (bytes.length == 0) return;
        if (primitive == GL_TRIANGLE_FAN) {
            vertices(GL_TRIANGLES, VertexArrays.triangles(bytes), colored);
            return;
        }
        boolean outline = (primitive == GL_LINES || primitive == GL_LINE_STRIP) && world.lineWidth > 1;
        var mesh = outline ? new Mesh(this, GL_QUADS, VertexArrays.outline(bytes, primitive), colored)
                : new Mesh(this, primitive, bytes, colored);
        draw(mesh, outline);
    }

    private int terrainPass(Mesh mesh, Style style) {
        // R196 can leave standard alpha blending enabled even on terrain pass zero.
        if (terrain == null || terrain.pass == 0 || !mesh.chunk || !mesh.light || !mesh.colored
                || style.topology() != VK_PRIMITIVE_TOPOLOGY_TRIANGLE_LIST || !style.writeDepth()
                || style.colorMask() != 15 || style.selection() || style.bias()
                || !(style.blend().equals(Blend.REPLACE) || style.blend().equals(Blend.ALPHA))
                || !textures.hasLightmap(terrain.pass == WATER_PASS || (terrain.pass == gridPass && grid.sun.w >= 0))) return 0;
        return terrain.pass;
    }

    void draw(Mesh mesh, boolean outline) {
        command(() -> {
            mesh.prepare(this);
            int topology = switch (mesh.mode) {
                case GL_QUADS, GL_TRIANGLES -> VK_PRIMITIVE_TOPOLOGY_TRIANGLE_LIST;
                case GL_TRIANGLE_STRIP -> VK_PRIMITIVE_TOPOLOGY_TRIANGLE_STRIP;
                case GL_LINES -> VK_PRIMITIVE_TOPOLOGY_LINE_LIST;
                case GL_LINE_STRIP -> VK_PRIMITIVE_TOPOLOGY_LINE_STRIP;
                default -> throw new UnsupportedOperationException("GL primitive " + mesh.mode);
            };
            boolean selection = enabled.contains(GL_COLOR_LOGIC_OP);
            int faces = outline || !enabled.contains(GL_CULL_FACE) ? VK_CULL_MODE_NONE : switch (cull) {
                case GL_BACK -> VK_CULL_MODE_BACK_BIT;
                case GL_FRONT -> VK_CULL_MODE_FRONT_BIT;
                default -> VK_CULL_MODE_FRONT_AND_BACK;
            };
            boolean test = enabled.contains(GL_DEPTH_TEST);
            var style = new Style(topology, enabled.contains(GL_BLEND) ? blend : Blend.REPLACE, mask, selection,
                    test ? depthFunc - GL_NEVER : -1, test && depthMask, faces, enabled.contains(GL_POLYGON_OFFSET_FILL));
            if (uniforms.remaining() < stride) {
                uniforms = org.lwjgl.BufferUtils.createByteBuffer(Math.multiplyExact(2, uniforms.capacity())).put(uniforms.flip());
            }
            world.store(this, mesh, uniforms);
            var mvp = projection.mul(model, new Matrix4f());
            if (pages != null) {
                mvp.get(uniforms.position(), uniforms);
                uniforms.position(uniforms.position() + 64);
            }
            var clip = scissor != null && enabled.contains(GL_SCISSOR_TEST) ? scissor.clip() : null;
            // Tag on replay: the same compiled mesh can also run in an unlit pass.
            int pass = terrainPass(mesh, style);
            var modulation = mesh.colored || selection ? new Vector4f(1) : new Vector4f(color);
            if (pass > 0 && pass != gridPass) modulation.set(0.2f, 1, 1, 1);
            draws.add(new Draw(mesh, style, view, clip, mvp,
                    modulation, enabled.contains(GL_ALPHA_TEST) ? alpha : -1,
                    textures.descriptor(0), textures.descriptor(1), draws.size(), world.factor, world.units,
                    outline ? world.lineWidth : 0, pass));
        });
    }

    int allocate(int count) {
        if (count <= 0) return 0;
        int first = nextList;
        nextList = Math.addExact(first, count);
        return first;
    }

    void beginList(int id, int type) {
        if (type != GL_COMPILE || id <= 0 || recording != null) throw new IllegalStateException("Expected GL_COMPILE");
        recordingId = id;
        recording = new DisplayList();
    }

    void beginChunkList(int id, int type) {
        beginList(id, type);
        recording.chunk = true;
        if (FrameMetrics.DETAIL) recordingStart = System.nanoTime();
    }

    void endList() {
        if (recording == null) throw new IllegalStateException("No active display list");
        release(lists.put(recordingId, recording));
        if (FrameMetrics.DETAIL && recording.chunk) {
            FrameMetrics.listRecord += System.nanoTime() - recordingStart;
            FrameMetrics.recordings++;
        }
        recording = null;
    }

    void call(int id) {
        command(() -> {
            var list = lists.get(id);
            if (list == null) return;
            // Give the compositor finished work during long CPU passes, before the next swap.
            if (VulkanContext.LAYER && (++replayCount & 63) == 0) renderer.publishCompleted();
            if (depth == 64) throw new IllegalStateException("Recursive display list " + id);
            boolean measure = FrameMetrics.DETAIL && list.chunk && depth == 0;
            long start = measure ? System.nanoTime() : 0;
            depth++;
            try { list.commands.forEach(Runnable::run); }
            finally { depth--; }
            if (measure) {
                FrameMetrics.listReplay += System.nanoTime() - start;
                FrameMetrics.replays++;
            }
        });
    }

    void releaseChunks() {
        terrain = null;
        if (grid != null) grid.reload();
        lists.values().removeIf(list -> {
            if (!list.chunk) return false;
            release(list);
            return true;
        });
    }

    void delete(int first, int count) {
        lists.entrySet().removeIf(entry -> {
            if (entry.getKey() < first || entry.getKey() >= (long) first + count) return false;
            release(entry.getValue());
            return true;
        });
    }

    private void release(DisplayList list) {
        if (list == null) return;
        for (var mesh : list.meshes) {
            if (mesh.fixed == null) continue;
            retired.add(() -> {
                if (mesh.page != null) mesh.page.release(mesh.offset, mesh.reserved);
                else mesh.fixed.close();
                if (FrameMetrics.ENABLED && mesh.chunk) FrameMetrics.liveChunks--;
            });
        }
    }

    @Override public void close() {
        buffers.close();
        release(recording);
        lists.values().forEach(this::release);
        retired.forEach(Runnable::run);
        textures.close();
    }
}
