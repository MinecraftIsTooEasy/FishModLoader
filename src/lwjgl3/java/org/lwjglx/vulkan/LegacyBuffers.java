package org.lwjglx.vulkan;

import java.nio.*;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;

import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL15.GL_ARRAY_BUFFER;
import static org.lwjgl.opengl.GL15.GL_ELEMENT_ARRAY_BUFFER;
import static org.lwjgl.vulkan.VK14.*;

/** Indexed draws using MITE's interleaved 32-byte vertex format. */
final class LegacyBuffers implements AutoCloseable {
    private final Map<Integer, UploadBuffer> storage = new HashMap<>();
    private final ArrayDeque<VertexArrays> stack = new ArrayDeque<>();
    private int next = 1;

    int generate() { return next++; }

    void push(LegacyScene scene, int mask) {
        if ((mask & GL_CLIENT_VERTEX_ARRAY_BIT) == 0) throw new UnsupportedOperationException("Client mask " + mask);
        stack.push(scene.arrays);
        scene.arrays = scene.arrays.copy();
    }

    VertexArrays pop() { return stack.pop(); }

    void bind(VertexArrays arrays, int target, int id) {
        switch (target) {
            case GL_ARRAY_BUFFER -> arrays.vertexBuffer = id;
            case GL_ELEMENT_ARRAY_BUFFER -> arrays.indexBuffer = id;
            default -> throw new UnsupportedOperationException("Buffer target " + target);
        }
        if (id >= next) next = Math.incrementExact(id);
    }

    void delete(LegacyScene scene, int id) {
        var old = storage.remove(id);
        if (old != null) scene.retired.add(old::close);
        if (scene.arrays.vertexBuffer == id) scene.arrays.vertexBuffer = 0;
        if (scene.arrays.indexBuffer == id) scene.arrays.indexBuffer = 0;
    }

    void upload(LegacyScene scene, int target, Buffer data) {
        int id = switch (target) {
            case GL_ARRAY_BUFFER -> scene.arrays.vertexBuffer;
            case GL_ELEMENT_ARRAY_BUFFER -> scene.arrays.indexBuffer;
            default -> throw new UnsupportedOperationException("Buffer target " + target);
        };
        if (id == 0) throw new IllegalStateException("No bound buffer");
        int size = Math.multiplyExact(data.remaining(), data instanceof ByteBuffer ? 1 : 4);
        if (size == 0) throw new IllegalArgumentException("Empty buffer");
        // The previous allocation can still be referenced by queued or in-flight draws.
        var buffer = new UploadBuffer(scene.vk, size, VK_BUFFER_USAGE_VERTEX_BUFFER_BIT | VK_BUFFER_USAGE_INDEX_BUFFER_BIT);
        try {
            switch (data) {
                case IntBuffer ints -> buffer.data.asIntBuffer().put(ints.slice());
                case FloatBuffer floats -> buffer.data.asFloatBuffer().put(floats.slice());
                case ByteBuffer bytes -> buffer.data.put(bytes.slice());
                default -> throw new UnsupportedOperationException("Unsupported buffer " + data);
            }
            buffer.flush(size);
        } catch (Throwable failure) {
            buffer.close();
            throw failure;
        }
        var old = storage.put(id, buffer);
        if (old != null) scene.retired.add(old::close);
    }

    void draw(LegacyScene scene, int mode, int count, int type, long offset) {
        if (count == 0) return;
        if (mode != GL_TRIANGLES || type != GL_UNSIGNED_INT || scene.isRecording())
            throw new UnsupportedOperationException("Expected indexed triangles outside a display list");
        var a = scene.arrays;
        var vertices = storage.get(a.positionId);
        var indices = storage.get(a.indexBuffer);
        if (vertices == null || indices == null || !a.vertexEnabled || !a.uvEnabled || !a.colorEnabled || !a.lightEnabled
                || a.uvId != a.positionId || a.colorId != a.positionId || a.lightId != a.positionId
                || (a.normalEnabled && a.normalId != a.positionId))
            throw new UnsupportedOperationException("Expected interleaved terrain buffers");
        if (count < 0 || offset < 0 || offset % 4 != 0 || offset > indices.data.capacity() - 4L * count)
            throw new IllegalArgumentException("Invalid index range");
        scene.draw(new LegacyScene.Mesh(vertices, indices, count, offset, a.normalEnabled), false);
    }

    @Override public void close() { storage.values().forEach(UploadBuffer::close); }
}
