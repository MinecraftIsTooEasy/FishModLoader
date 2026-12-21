package org.lwjglx.opengl;

import org.lwjgl.opengl.GL11;

import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.nio.ShortBuffer;

public final class GL11Compat {
    private GL11Compat() {}

    public static void glViewport(int x, int y, int width, int height) {
        double sx = (double) Display.getFramebufferWidth() / Display.getWidth();
        double sy = (double) Display.getFramebufferHeight() / Display.getHeight();
        GL11.glViewport((int) Math.round(x * sx), (int) Math.round(y * sy),
                (int) Math.round(width * sx), (int) Math.round(height * sy));
    }

    public static void glColorPointer(int size, boolean unsigned, int stride, ByteBuffer data) {
        GL11.glColorPointer(size, unsigned ? GL11.GL_UNSIGNED_BYTE : GL11.GL_BYTE, stride, data);
    }

    public static void glNormalPointer(int stride, ByteBuffer data) {
        GL11.glNormalPointer(GL11.GL_BYTE, stride, data);
    }

    public static void glTexCoordPointer(int size, int stride, FloatBuffer data) {
        GL11.glTexCoordPointer(size, GL11.GL_FLOAT, stride, data);
    }

    public static void glTexCoordPointer(int size, int stride, ShortBuffer data) {
        GL11.glTexCoordPointer(size, GL11.GL_SHORT, stride, data);
    }

    public static void glVertexPointer(int size, int stride, FloatBuffer data) {
        GL11.glVertexPointer(size, GL11.GL_FLOAT, stride, data);
    }
}
