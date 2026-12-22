package org.lwjglx.vulkan;

import java.nio.*;

import static org.lwjgl.opengl.GL11.*;

/** Snapshot the active client arrays before the next Tessellator batch reuses them. */
final class VertexArrays {
    static final int STRIDE = 32;
    FloatBuffer positions, uv;
    ShortBuffer light;
    ByteBuffer colors, normals;
    int positionStride, uvStride, lightStride, colorStride, normalStride;
    boolean vertexEnabled, uvEnabled, lightEnabled, colorEnabled, normalEnabled;
    int clientUnit;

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
