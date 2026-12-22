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
    private static void enable(int cap, boolean value) {
        var s = scene();
        s.command(() -> {
            if (cap == GL_TEXTURE_2D) s.textures.enabled[s.unit] = value;
            else if (value) s.enabled.add(cap);
            else s.enabled.remove(cap);
        });
    }
    public static void glEnable(int cap) { enable(cap, true); }
    public static void glDisable(int cap) { enable(cap, false); }
    public static boolean glIsEnabled(int cap) {
        var s = scene();
        return cap == GL_TEXTURE_2D ? s.textures.enabled[s.unit] : s.enabled.contains(cap);
    }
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

    // R196 FontRenderer emits one four-vertex strip per ASCII or Unicode glyph.
    public static void glBegin(int mode) {
        if (mode != GL_TRIANGLE_STRIP) throw new UnsupportedOperationException("Immediate mode " + mode);
        scene().glyph.clear();
    }
    public static void glTexCoord2f(float u, float v) {
        var s = scene();
        s.u = u;
        s.v = v;
    }
    public static void glVertex3f(float x, float y, float z) {
        var s = scene();
        s.glyph.putFloat(x).putFloat(y).putFloat(z).putFloat(s.u).putFloat(s.v).putInt(-1).putLong(0);
    }
    public static void glEnd() {
        var s = scene();
        if (s.glyph.hasRemaining()) throw new IllegalStateException("Incomplete glyph strip");
        s.vertices(GL_TRIANGLE_STRIP, s.glyph.array().clone(), false);
    }

    public static int glGenTextures() { return scene().textures.generate(); }
    public static void glDeleteTextures(int id) { scene().textures.delete(id); }
    public static void glBindTexture(int target, int id) {
        var s = scene();
        s.command(() -> s.textures.bind(id));
    }
    public static void glTexParameteri(int target, int name, int value) { scene().textures.parameter(name, value); }
    public static void glTexParameterf(int target, int name, float value) { glTexParameteri(target, name, (int)value); }
    private static void checkPixels(int format, int type) {
        if (format != org.lwjgl.opengl.GL12.GL_BGRA || type != org.lwjgl.opengl.GL12.GL_UNSIGNED_INT_8_8_8_8_REV)
            throw new UnsupportedOperationException("Expected packed BGRA8");
    }
    public static void glTexImage2D(int target, int level, int internal, int w, int h, int border,
                                    int format, int type, ByteBuffer pixels) {
        if (target != GL_PROXY_TEXTURE_2D || pixels != null) throw new UnsupportedOperationException("Expected texture proxy");
        var s = scene();
        s.textures.proxyWidth = Math.max(w, h) <= s.vk.maxTextureSize ? w : 0;
    }
    public static int glGetTexLevelParameteri(int target, int level, int name) {
        if (target != GL_PROXY_TEXTURE_2D || name != GL_TEXTURE_WIDTH) throw new UnsupportedOperationException("Texture query");
        return scene().textures.proxyWidth;
    }
    public static void glTexImage2D(int target, int level, int internal, int w, int h, int border,
                                    int format, int type, IntBuffer pixels) {
        checkPixels(format, type);
        scene().textures.allocate(w, h);
        if (pixels != null) scene().textures.upload(0, 0, w, h, pixels);
    }
    public static void glTexSubImage2D(int target, int level, int x, int y, int w, int h,
                                       int format, int type, IntBuffer pixels) {
        checkPixels(format, type);
        scene().textures.upload(x, y, w, h, pixels);
    }
    public static void glCopyTexSubImage2D(int target, int level, int dx, int dy, int x, int y, int w, int h) {
        scene().textures.copy(dx, dy, x, y, w, h);
    }
    public static void glPixelStorei(int name, int value) {
        if ((name != GL_PACK_ALIGNMENT && name != GL_UNPACK_ALIGNMENT) || (value != 1 && value != 4))
            throw new UnsupportedOperationException("Expected packed rows");
    }
    public static void glReadPixels(int x, int y, int w, int h, int format, int type, IntBuffer out) {
        checkPixels(format, type);
        var s = scene();
        var frame = s.renderer.captureFrame();
        if (frame == null || x < 0 || y < 0 || w > frame.width() - x || h > frame.height() - y)
            throw new IllegalStateException("Framebuffer changed during screenshot");
        s.presented = true;
        var data = ByteBuffer.wrap(frame.pixels()).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer();
        var dst = out.slice();
        for (int row = 0; row < h; row++) {
            int offset = (frame.height() - y - row - 1) * frame.width() + x;
            if (frame.bgra()) dst.put(data.slice(offset, w));
            else for (int col = 0; col < w; col++) {
                int argb = data.get(offset + col);
                dst.put((argb & 0xff00ff00) | (argb & 255) << 16 | (argb >> 16 & 255));
            }
        }
    }

    public static String glGetString(int name) {
        return switch (name) {
            case GL_VENDOR -> "FishLoader";
            case GL_RENDERER -> Display.getAdapter();
            case GL_VERSION -> "Vulkan " + Display.getVersion();
            default -> "";
        };
    }
    public static int glGetError() { return GL_NO_ERROR; } // Invalid operations throw at the call site.
    public static boolean glGetBoolean(int name) { return name == GL_DEPTH_WRITEMASK ? scene().depthMask : glIsEnabled(name); }
    public static int glGetInteger(int name) { return name == GL_MAX_TEXTURE_SIZE ? scene().vk.maxTextureSize : 0; }
    public static void glGetInteger(int name, IntBuffer out) {
        if (name != GL_VIEWPORT) throw new UnsupportedOperationException("Integer query " + name);
        var view = scene().view;
        out.slice().put(view.x()).put(view.y()).put(view.width()).put(view.height());
    }

    // Menu layers are submitted in painter's order, without a depth attachment or lighting.
    public static void glClear(int mask) {
        if ((mask & GL_COLOR_BUFFER_BIT) != 0) scene().finishFrame();
    }
    public static void glClearDepth(double value) {
        if (value != 1) throw new UnsupportedOperationException("Non-default depth clear");
    }
    public static void glDepthMask(boolean value) { scene().depthMask = value; }
    public static void glDepthFunc(int func) { scene().depthFunc = func; }
    public static void glCullFace(int mode) { scene().cull = mode; }
    public static void glShadeModel(int model) { scene().shading = model; }
    public static void glNormal3f(float x, float y, float z) { /* Unlit menu vertices. */ }
    public static void glFlush() { /* Display.update submits the complete scene. */ }
    public static void glLogicOp(int op) {
        if (op != GL_OR_REVERSE) throw new UnsupportedOperationException("Logic operation " + op);
    }

    // Keep world-only and capability-gated descriptors linkable without entering native OpenGL.
    private static UnsupportedOperationException unavailable(String call) {
        return new UnsupportedOperationException(call + " is unavailable in the Vulkan menu preview");
    }
    public static void glMultiTexCoord2f(int unit, float u, float v) { throw unavailable("glMultiTexCoord2f"); }
    public static void glBeginQuery(int target, int id) { throw unavailable("glBeginQuery"); }
    public static void glEndQuery(int target) { throw unavailable("glEndQuery"); }
    public static void glGenQueries(IntBuffer ids) { throw unavailable("glGenQueries"); }
    public static void glGetQueryObjectu(int id, int name, IntBuffer out) { throw unavailable("glGetQueryObjectu"); }
    public static void glBindBuffer(int target, int id) { throw unavailable("glBindBuffer"); }
    public static void glBufferData(int target, ByteBuffer data, int usage) { throw unavailable("glBufferData"); }
    public static void glGenBuffers(IntBuffer ids) { throw unavailable("glGenBuffers"); }
    public static void glColorPointer(int size, int type, int stride, long offset) { throw unavailable("VBO colors"); }
    public static void glNormalPointer(int type, int stride, long offset) { throw unavailable("VBO normals"); }
    public static void glTexCoordPointer(int size, int type, int stride, long offset) { throw unavailable("VBO UVs"); }
    public static void glVertexPointer(int size, int type, int stride, long offset) { throw unavailable("VBO vertices"); }
    public static void glColorMaterial(int face, int mode) { throw unavailable("glColorMaterial"); }
    public static void glFog(int name, FloatBuffer value) { throw unavailable("glFog"); }
    public static void glFogf(int name, float value) { throw unavailable("glFogf"); }
    public static void glFogi(int name, int value) { throw unavailable("glFogi"); }
    public static void glLight(int light, int name, FloatBuffer value) { throw unavailable("glLight"); }
    public static void glLightModel(int name, FloatBuffer value) { throw unavailable("glLightModel"); }
    public static void glLineWidth(float width) { throw unavailable("glLineWidth"); }
    public static void glPolygonOffset(float factor, float units) { throw unavailable("glPolygonOffset"); }
    public static void glPopAttrib() { throw unavailable("glPopAttrib"); }
    public static void glPushAttrib(int mask) { throw unavailable("glPushAttrib"); }
    public static void glTexGen(int coord, int name, FloatBuffer value) { throw unavailable("glTexGen"); }
    public static void glTexGeni(int coord, int name, int value) { throw unavailable("glTexGeni"); }
}
