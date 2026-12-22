package org.lwjglx.vulkan;

import org.lwjglx.opengl.Display;

import java.nio.*;

import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL13.GL_TEXTURE0;

/** Static targets for the legacy GL descriptors used by MITE. */
public final class LegacyGL {
    private static final ThreadLocal<LegacyScene> current = new ThreadLocal<>();

    private LegacyGL() {}

    static void attach(LegacyScene scene) { current.set(scene); }
    static void detach() { current.remove(); }

    static LegacyScene scene() {
        var scene = current.get();
        if (scene == null) throw new IllegalStateException("No Vulkan scene on " + Thread.currentThread().getName());
        return scene;
    }

    public static void glMatrixMode(int mode) {
        var s = scene();
        s.command(() -> s.mode = mode);
    }
    public static void glLoadIdentity() { var s = scene(); s.command(() -> s.matrix().identity()); }
    public static void glPushMatrix() { var s = scene(); s.command(() -> s.matrix().pushMatrix()); }
    public static void glPopMatrix() { var s = scene(); s.command(() -> s.matrix().popMatrix()); }
    public static void glTranslatef(float x, float y, float z) { var s = scene(); s.command(() -> s.matrix().translate(x, y, z)); }
    public static void glTranslated(double x, double y, double z) { glTranslatef((float)x, (float)y, (float)z); }
    public static void glScalef(float x, float y, float z) { var s = scene(); s.command(() -> s.matrix().scale(x, y, z)); }
    public static void glScaled(double x, double y, double z) { glScalef((float)x, (float)y, (float)z); }
    public static void glRotatef(float angle, float x, float y, float z) {
        var s = scene();
        float length = (float)Math.sqrt(x*x + y*y + z*z);
        if (length > 0) s.command(() -> s.matrix().rotate((float)Math.toRadians(angle), x/length, y/length, z/length));
    }
    public static void glOrtho(double left, double right, double bottom, double top, double near, double far) {
        var s = scene();
        s.command(() -> s.matrix().ortho((float)left, (float)right, (float)bottom, (float)top, (float)near, (float)far));
    }
    public static void gluPerspective(float fov, float aspect, float near, float far) {
        var s = scene();
        s.command(() -> s.matrix().perspective((float)Math.toRadians(fov), aspect, near, far));
    }
    public static void glGetFloat(int name, FloatBuffer out) {
        var s = scene();
        switch (name) {
            case GL_MODELVIEW_MATRIX -> s.model.get(out);
            case GL_PROJECTION_MATRIX -> s.projection.get(out);
            case GL_TEXTURE_MATRIX -> s.texture[s.unit].get(out);
            default -> throw new UnsupportedOperationException("GL matrix " + name);
        }
    }
    public static void glColor3f(float r, float g, float b) { glColor4f(r, g, b, 1); }
    public static void glColor4f(float r, float g, float b, float a) {
        var s = scene();
        s.command(() -> s.color.set(r, g, b, a));
    }
    public static void glEnable(int cap) { var s = scene(); s.command(() -> s.enabled.add(cap)); }
    public static void glDisable(int cap) { var s = scene(); s.command(() -> s.enabled.remove(cap)); }
    public static boolean glIsEnabled(int cap) { return scene().enabled.contains(cap); }
    public static void glAlphaFunc(int function, float alpha) {
        var s = scene();
        if (function != GL_GREATER) throw new UnsupportedOperationException("Alpha function " + function);
        s.command(() -> s.alpha = alpha);
    }
    public static void glBlendFunc(int source, int destination) {
        var s = scene();
        s.command(() -> { s.source = source; s.destination = destination; });
    }
    public static void glColorMask(boolean r, boolean g, boolean b, boolean a) {
        var s = scene();
        s.command(() -> s.mask = (r ? 1 : 0) | (g ? 2 : 0) | (b ? 4 : 0) | (a ? 8 : 0));
    }
    public static void glClearColor(float r, float g, float b, float a) { scene().clear.set(r, g, b, a); }
    public static void glViewport(int x, int y, int w, int h) { scene().view = new LegacyScene.View(x, y, w, h); }
    public static void windowViewport(int x, int y, int w, int h) {
        double sx = (double) Display.getFramebufferWidth() / Display.getWidth();
        double sy = (double) Display.getFramebufferHeight() / Display.getHeight();
        glViewport((int)Math.round(x*sx), (int)Math.round(y*sy), (int)Math.round(w*sx), (int)Math.round(h*sy));
    }
    public static void glActiveTexture(int unit) { var s = scene(); s.command(() -> s.unit = unit - GL_TEXTURE0); }
    public static void glClientActiveTexture(int unit) { scene().arrays.clientUnit = unit - GL_TEXTURE0; }
    public static void glEnableClientState(int value) { scene().arrays.enable(value, true); }
    public static void glDisableClientState(int value) { scene().arrays.enable(value, false); }
    public static void glVertexPointer(int size, int stride, FloatBuffer data) {
        if (size != 3) throw new IllegalArgumentException("Expected XYZ");
        var a = scene().arrays;
        a.positions = data.slice();
        a.positionStride = stride == 0 ? size : stride / Float.BYTES;
    }
    public static void glTexCoordPointer(int size, int stride, FloatBuffer data) {
        var a = scene().arrays;
        a.uv = data.slice();
        a.uvStride = stride == 0 ? size : stride / Float.BYTES;
    }
    public static void glTexCoordPointer(int size, int stride, ShortBuffer data) {
        var a = scene().arrays;
        a.light = data.slice();
        a.lightStride = stride == 0 ? size : stride / Short.BYTES;
    }
    public static void glColorPointer(int size, boolean unsigned, int stride, ByteBuffer data) {
        if (!unsigned || size != 4) throw new IllegalArgumentException("Expected RGBA8");
        var a = scene().arrays;
        a.colors = data.slice();
        a.colorStride = stride == 0 ? size : stride;
    }
    public static void glNormalPointer(int stride, ByteBuffer data) {
        var a = scene().arrays;
        a.normals = data.slice();
        a.normalStride = stride == 0 ? 3 : stride;
    }
    public static void glDrawArrays(int mode, int first, int count) {
        var s = scene();
        s.vertices(mode, s.arrays.snapshot(first, count), s.arrays.colorEnabled);
    }
    public static int glGenLists(int count) { return scene().allocate(count); }
    public static void glNewList(int id, int mode) { scene().beginList(id, mode); }
    public static void glEndList() { scene().endList(); }
    public static void glCallList(int id) { scene().call(id); }
    public static void glCallLists(IntBuffer ids) {
        for (int i = ids.position(); i < ids.limit(); i++) glCallList(ids.get(i));
    }
    public static void glDeleteLists(int first, int count) { scene().delete(first, count); }
}
