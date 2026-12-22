package org.lwjglx.vulkan;

import org.joml.Matrix4f;
import org.joml.Matrix4fStack;
import org.joml.Vector4f;

import java.util.*;

import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.vulkan.VK14.*;

/** Render-thread state. A display list keeps geometry and ordered operations, never the camera. */
final class LegacyScene implements AutoCloseable {
    record View(int x, int y, int width, int height) {}
    record Style(int topology, int source, int destination, int colorMask) {}
    record Draw(Mesh mesh, Style style, View view, Matrix4f mvp, Vector4f color, float alpha) {}
    private record DisplayList(List<Runnable> commands, List<Mesh> meshes) {
        DisplayList() { this(new ArrayList<>(), new ArrayList<>()); }
    }

    static final class Mesh {
        final int mode, count;
        final boolean colored;
        final byte[] dynamic;
        final UploadBuffer fixed;

        Mesh(LegacyScene scene, int mode, byte[] vertices, boolean colored) {
            this.mode = mode;
            this.colored = colored;
            count = vertices.length / VertexArrays.STRIDE;
            if (scene.recording == null) {
                fixed = null;
                dynamic = vertices;
            } else {
                dynamic = null;
                fixed = new UploadBuffer(scene.vk, vertices.length, VK_BUFFER_USAGE_VERTEX_BUFFER_BIT);
                fixed.data.put(vertices);
                fixed.flush(vertices.length);
                scene.recording.meshes.add(this);
                scene.uploads++;
            }
        }
    }

    final VulkanContext vk;
    final VertexArrays arrays = new VertexArrays();
    final Matrix4fStack model = new Matrix4fStack(64), projection = new Matrix4fStack(16);
    final Matrix4fStack[] texture = {new Matrix4fStack(16), new Matrix4fStack(16)};
    final Vector4f color = new Vector4f(1), clear = new Vector4f();
    final Set<Integer> enabled = new HashSet<>();
    final List<Draw> draws = new ArrayList<>();
    final List<Runnable> retired = new ArrayList<>();
    private final Map<Integer, DisplayList> lists = new HashMap<>();
    private DisplayList recording;
    private int recordingId, nextList = 1, depth;
    int uploads, mode = GL_MODELVIEW, unit, source = GL_ONE, destination = GL_ZERO, mask = 15;
    float alpha;
    View view;

    LegacyScene(VulkanContext vk) { this.vk = vk; }

    Matrix4fStack matrix() {
        return switch (mode) {
            case GL_MODELVIEW -> model;
            case GL_PROJECTION -> projection;
            case GL_TEXTURE -> texture[unit];
            default -> throw new IllegalStateException("Unknown matrix mode " + mode);
        };
    }

    void command(Runnable operation) {
        if (recording == null) operation.run();
        else recording.commands.add(operation);
    }

    void vertices(int primitive, byte[] bytes, boolean colored) {
        if (bytes.length == 0) return;
        var mesh = new Mesh(this, primitive, bytes, colored);
        command(() -> {
            int topology = switch (primitive) {
                case GL_QUADS, GL_TRIANGLES -> VK_PRIMITIVE_TOPOLOGY_TRIANGLE_LIST;
                case GL_TRIANGLE_STRIP -> VK_PRIMITIVE_TOPOLOGY_TRIANGLE_STRIP;
                case GL_LINES -> VK_PRIMITIVE_TOPOLOGY_LINE_LIST;
                case GL_LINE_STRIP -> VK_PRIMITIVE_TOPOLOGY_LINE_STRIP;
                default -> throw new UnsupportedOperationException("GL primitive " + primitive);
            };
            boolean blend = enabled.contains(GL_BLEND);
            var style = new Style(topology, blend ? source : GL_ONE, blend ? destination : GL_ZERO, mask);
            draws.add(new Draw(mesh, style, view, projection.mul(model, new Matrix4f()),
                    mesh.colored ? new Vector4f(1) : new Vector4f(color), enabled.contains(GL_ALPHA_TEST) ? alpha : -1));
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

    void endList() {
        if (recording == null) throw new IllegalStateException("No active display list");
        release(lists.put(recordingId, recording));
        recording = null;
    }

    void call(int id) {
        command(() -> {
            var list = lists.get(id);
            if (list == null) return;
            if (depth == 64) throw new IllegalStateException("Recursive display list " + id);
            depth++;
            try { list.commands.forEach(Runnable::run); }
            finally { depth--; }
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
        if (list != null) for (var mesh : list.meshes) retired.add(mesh.fixed::close);
    }

    @Override public void close() {
        release(recording);
        lists.values().forEach(this::release);
        retired.forEach(Runnable::run);
    }
}
