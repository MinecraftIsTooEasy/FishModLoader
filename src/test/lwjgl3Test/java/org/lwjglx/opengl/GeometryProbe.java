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
            System.out.println("Indexed quads, nonzero first, matrix stack, nested display lists, replacement and deletion passed");
        } finally {
            Display.destroy();
        }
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
