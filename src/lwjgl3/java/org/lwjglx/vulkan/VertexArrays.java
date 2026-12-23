package org.lwjglx.vulkan;

import java.nio.*;

import static org.lwjgl.opengl.GL11.*;

/** Snapshot the active client arrays before the next Tessellator batch reuses them. */
final class VertexArrays implements Cloneable {
    static final int STRIDE = 32;
    FloatBuffer positions, uv;
    ShortBuffer light;
    ByteBuffer colors, normals;
    int positionStride, uvStride, lightStride, colorStride, normalStride;
    boolean vertexEnabled, uvEnabled, lightEnabled, colorEnabled, normalEnabled;
    int clientUnit, vertexBuffer, indexBuffer;
    int positionId, uvId, colorId, lightId, normalId;

    VertexArrays copy() {
        // Client state saves pointer references, not the contents of the underlying buffers.
        try { return (VertexArrays) super.clone(); }
        catch (CloneNotSupportedException impossible) { throw new AssertionError(impossible); }
    }

    int pointer(int stride, long offset, int expected, boolean format) {
        if (vertexBuffer == 0 || stride != STRIDE || offset != expected || !format)
            throw new UnsupportedOperationException("Expected interleaved terrain vertex format at offset " + expected);
        return vertexBuffer;
    }

    void enable(int array, boolean value) {
        switch (array) {
            case GL_VERTEX_ARRAY -> vertexEnabled = value;
            case GL_TEXTURE_COORD_ARRAY -> {
                if (clientUnit == 0) uvEnabled = value;
                else lightEnabled = value;
            }
            case GL_COLOR_ARRAY -> colorEnabled = value;
            case GL_NORMAL_ARRAY -> normalEnabled = value;
            default -> throw new UnsupportedOperationException("Client array " + array);
        }
    }

    // MoltenVK does not guarantee triangle fans. Preserve the GL fan's last provoking vertex.
    static byte[] triangles(byte[] vertices) {
        int triangles = Math.max(0, vertices.length / STRIDE - 2);
        var out = ByteBuffer.allocate(Math.multiplyExact(triangles, 3 * STRIDE));
        for (int i = 0; i < triangles; i++) {
            out.put(vertices, (i + 2) * STRIDE, STRIDE);
            out.put(vertices, 0, STRIDE);
            out.put(vertices, (i + 1) * STRIDE, STRIDE);
        }
        return out.array();
    }

    // Selection boxes have no vertex UVs or normals. Reuse those slots for the other
    // endpoint so the shader can extrude each segment in framebuffer coordinates.
    static byte[] outline(byte[] vertices, int mode) {
        int step = mode == GL_LINES ? 2 : 1;
        int segments = Math.max(0, (vertices.length / STRIDE - 1 + step - 1) / step);
        var out = ByteBuffer.allocate(Math.multiplyExact(segments, 4 * STRIDE));
        for (int i = 0; i < segments; i++) {
            for (int corner = 0; corner < 4; corner++) {
                int end = corner == 1 || corner == 2 ? 1 : 0;
                int here = (i * step + end) * STRIDE;
                int other = (i * step + 1 - end) * STRIDE;
                out.put(vertices, here, 12).put(vertices, other, 8).put(vertices, here + 20, 4)
                        .put(vertices, other + 8, 4).put(vertices, here + 28, 4);
            }
        }
        return out.array();
    }

    byte[] snapshot(int first, int count) {
        if (!vertexEnabled || first < 0 || count < 0) throw new IllegalArgumentException("Invalid vertex range");
        var data = ByteBuffer.allocate(Math.multiplyExact(count, STRIDE)).order(ByteOrder.nativeOrder());
        for (int i = 0; i < count; i++) {
            int vertex = first + i;
            int p = vertex * positionStride, t = vertex * uvStride;
            data.putFloat(positions.get(p)).putFloat(positions.get(p + 1)).putFloat(positions.get(p + 2));
            data.putFloat(uvEnabled ? uv.get(t) : 0).putFloat(uvEnabled ? uv.get(t + 1) : 0);
            if (colorEnabled) data.put(colors.slice(vertex * colorStride, 4));
            else data.putInt(-1);
            if (normalEnabled) data.put(normals.slice(vertex * normalStride, 3)).put((byte) 0);
            else data.putInt(0);
            if (lightEnabled) data.putShort(light.get(vertex * lightStride)).putShort(light.get(vertex * lightStride + 1));
            else data.putInt(0);
        }
        return data.array();
    }
}
