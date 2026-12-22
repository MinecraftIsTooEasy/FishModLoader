package org.lwjglx.opengl;

import org.lwjglx.graphics.RendererMode;
import org.lwjglx.vulkan.VulkanRenderer;

import java.nio.FloatBuffer;
import java.nio.IntBuffer;

import static org.lwjgl.opengl.GL11.GL_COMPILE;
import static org.lwjgl.opengl.GL11.GL_MODELVIEW;
import static org.lwjgl.opengl.GL11.GL_PROJECTION;
import static org.lwjgl.opengl.GL11.GL_QUADS;
import static org.lwjgl.opengl.GL11.GL_VERTEX_ARRAY;
import static org.lwjglx.vulkan.LegacyGL.*;

public final class GeometryProbe {
    public static void main(String[] args) throws Exception {
        Display.setDisplayMode(new DisplayMode(480, 320));
        try {
            var vk = (VulkanRenderer) Display.create(new PixelFormat(), RendererMode.VULKAN);
            vk.beginLegacy();
            glMatrixMode(GL_PROJECTION);
            glOrtho(-1, 1, -1, 1, -1, 1);
            glMatrixMode(GL_MODELVIEW);
            int list = glGenLists(2);
            compile(list, 1, 0);
            glNewList(list + 1, GL_COMPILE);
            glCallList(list);
            glEndList();
            for (int i = 0; i < 8; i++) {
                glPushMatrix();
                glTranslatef(i % 2 == 0 ? -.5f : .5f, 0, 0);
                glCallLists(IntBuffer.wrap(new int[]{list + 1}));
                glPopMatrix();
                var capture = vk.captureFrame();
                boolean left = i % 2 == 0;
                assertColor(capture, left ? 1 : 3, 255, 0);
                assertColor(capture, left ? 3 : 1, 0, 0);
            }
            if (vk.staticUploads() != 1) throw new AssertionError("Display list was reuploaded");
            glCallList(list);
            Display.update();
            compile(list, 0, 1);
            glCallList(list + 1);
            glDeleteLists(list, 2);
            assertColor(vk.captureFrame(), 2, 0, 255);
            glCallList(list);
            assertColor(vk.captureFrame(), 2, 0, 0);
            if (vk.staticUploads() != 2) throw new AssertionError("Incorrect mesh lifetime");
            verifyMenuPixels(vk);
            System.out.println("Indexed quads, nonzero first, matrix stack, nested display lists, replacement and deletion passed");
        } finally {
            Display.destroy();
        }
    }

    private static void verifyMenuPixels(VulkanRenderer vk) {
        int texture = glGenTextures();
        int target = org.lwjgl.opengl.GL11.GL_TEXTURE_2D;
        int bgra = org.lwjgl.opengl.GL12.GL_BGRA;
        int packed = org.lwjgl.opengl.GL12.GL_UNSIGNED_INT_8_8_8_8_REV;
        glEnable(target);
        glBindTexture(target, texture);
        glColor3f(1, 1, 1);
        var pixels = IntBuffer.wrap(new int[]{0, 0xff123456}).position(1);
        glTexImage2D(target, 0, org.lwjgl.opengl.GL11.GL_RGBA, 1, 1, 0, bgra, packed, pixels);
        strip(-1, 0);
        pixels.put(1, 0xff789abc);
        glTexSubImage2D(target, 0, 0, 0, 1, 1, bgra, packed, pixels);
        strip(0, 1);
        glDeleteTextures(texture);
        glDisable(target);
        glEnable(org.lwjgl.opengl.GL11.GL_COLOR_LOGIC_OP);
        glLogicOp(org.lwjgl.opengl.GL11.GL_OR_REVERSE);
        glColor4f(0, 0, 255, 255);
        strip(-.25f, .25f);
        glDisable(org.lwjgl.opengl.GL11.GL_COLOR_LOGIC_OP);
        var frame = vk.captureFrame();
        assertColor(frame, 1, 0x12, 0x34);
        assertColor(frame, 3, 0x78, 0x9a);
        int i = (frame.height() / 2 * frame.width() + frame.width() * 9 / 16) * 4;
        int r = frame.pixels()[i + (frame.bgra() ? 2 : 0)] & 255;
        int g = frame.pixels()[i + 1] & 255;
        int b = frame.pixels()[i + (frame.bgra() ? 0 : 2)] & 255;
        if (r != 0x87 || g != 0x65 || b != 255) throw new AssertionError("Selection RGB " + r + "/" + g + "/" + b);
        System.out.println("Ordered texture uploads, glyph strips, texture deletion and blue OR_REVERSE selection passed");
    }

    private static void strip(float left, float right) {
        glBegin(org.lwjgl.opengl.GL11.GL_TRIANGLE_STRIP);
        glTexCoord2f(0, 0);
        glVertex3f(left, -1, 0);
        glVertex3f(left, 1, 0);
        glVertex3f(right, -1, 0);
        glVertex3f(right, 1, 0);
        glEnd();
    }

    private static void compile(int list, int r, int g) {
        var data = FloatBuffer.allocate(8 * 8);
        int i = 4;
        for (float[] v : new float[][]{{-.3f,-.3f}, {.3f,-.3f}, {.3f,.3f}, {-.3f,.3f}}) {
            data.put(i*8, v[0]).put(i*8+1, v[1]);
            i++;
        }
        glNewList(list, GL_COMPILE);
        glColor3f(r, g, 0);
        glVertexPointer(3, 32, data);
        glEnableClientState(GL_VERTEX_ARRAY);
        glDrawArrays(GL_QUADS, 4, 4);
        glDisableClientState(GL_VERTEX_ARRAY);
        glEndList();
        java.util.Arrays.fill(data.array(), 0);
    }

    private static void assertColor(VulkanRenderer.Capture frame, int quarter, int r, int g) {
        int i = (frame.height()/2 * frame.width() + frame.width()*quarter/4)*4;
        if ((frame.pixels()[i + (frame.bgra() ? 2 : 0)] & 255) != r || (frame.pixels()[i+1] & 255) != g)
            throw new AssertionError("Incorrect pixel at quarter " + quarter);
    }
}
