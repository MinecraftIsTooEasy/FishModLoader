package org.lwjglx.vulkan;

import org.joml.Matrix4fc;
import org.joml.Vector4f;
import org.lwjglx.graphics.FrameMetrics;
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
    private static Matrix4fc matrix(int name) {
        var s = scene();
        return switch (name) {
            case GL_MODELVIEW_MATRIX -> s.model;
            case GL_PROJECTION_MATRIX -> s.projection;
            case GL_TEXTURE_MATRIX -> s.texture[s.unit];
            default -> throw new UnsupportedOperationException("GL matrix " + name);
        };
    }
    public static void glGetFloat(int name, FloatBuffer out) {
        var matrix = matrix(name);
        if (out.remaining() < 16) throw new BufferOverflowException();
        for (int i = 0; i < 16; i++) out.put(out.position() + i, matrix.get(i / 4, i % 4));
    }
    public static void glGetDouble(int name, DoubleBuffer out) {
        var matrix = matrix(name);
        if (out.remaining() < 16) throw new BufferOverflowException();
        for (int i = 0; i < 16; i++) out.put(out.position() + i, matrix.get(i / 4, i % 4));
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
        // The fragment shader tests >. Move the threshold by one float for >=.
        float ref = Math.clamp(alpha, 0f, 1f);
        float threshold = switch (function) {
            case GL_GREATER -> ref;
            case GL_GEQUAL -> ref == 0 ? -1f : Math.nextDown(ref);
            default -> throw new UnsupportedOperationException("Alpha function " + function);
        };
        s.command(() -> s.alpha = threshold);
    }
    public static void glBlendFunc(int source, int destination) {
        glBlendFuncSeparate(source, destination, source, destination);
    }
    public static void glBlendFuncSeparate(int source, int destination, int sourceAlpha, int destinationAlpha) {
        var s = scene();
        s.command(() -> s.blend = new LegacyScene.Blend(source, destination, sourceAlpha, destinationAlpha));
    }
    public static void glColorMask(boolean r, boolean g, boolean b, boolean a) {
        var s = scene();
        s.command(() -> s.mask = (r ? 1 : 0) | (g ? 2 : 0) | (b ? 4 : 0) | (a ? 8 : 0));
    }
    public static void glClearColor(float r, float g, float b, float a) { scene().clear.set(r, g, b, a); }
    public static void glViewport(int x, int y, int w, int h) { scene().view = new LegacyScene.View(x, y, w, h); }
    public static void glScissor(int x, int y, int w, int h) {
        if (w < 0 || h < 0) throw new IllegalArgumentException("Negative scissor size");
        var s = scene();
        var box = new LegacyScene.View(x, y, w, h);
        s.command(() -> s.scissor = LegacyScene.Scissor.window(box, Display.getWidth(), Display.getHeight(),
                Display.getFramebufferWidth(), Display.getFramebufferHeight()));
    }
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
        long start = FrameMetrics.DETAIL ? System.nanoTime() : 0;
        byte[] vertices = s.arrays.snapshot(first, count);
        if (FrameMetrics.DETAIL) {
            FrameMetrics.vertexSnapshot += System.nanoTime() - start;
            FrameMetrics.vertexBytes += vertices.length;
        }
        s.vertices(mode, vertices, s.arrays.colorEnabled);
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
    public static void glTexParameteri(int target, int name, int value) {
        var s = scene();
        s.command(() -> s.textures.parameter(name, value));
    }
    public static int glGetTexParameteri(int target, int name) {
        if (target != GL_TEXTURE_2D) throw new UnsupportedOperationException("Texture target " + target);
        return scene().textures.parameter(name);
    }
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
        var s = scene();
        var data = textureData(s, pixels, w, h);
        s.command(() -> {
            s.textures.allocate(level, w, h);
            if (data != null) s.textures.upload(level, 0, 0, w, h, data);
        });
    }
    public static void glTexSubImage2D(int target, int level, int x, int y, int w, int h,
                                       int format, int type, IntBuffer pixels) {
        checkPixels(format, type);
        var s = scene();
        var data = textureData(s, pixels, w, h);
        s.command(() -> s.textures.upload(level, x, y, w, h, data));
    }

    // GL_COMPILE stores the pixels now, but resolves the active unit and binding on every replay.
    private static IntBuffer textureData(LegacyScene s, IntBuffer pixels, int w, int h) {
        if (pixels == null || !s.isRecording()) return pixels;
        var source = pixels.slice(pixels.position(), Math.multiplyExact(w, h));
        return IntBuffer.allocate(source.remaining()).put(source).flip();
    }
    public static void glCopyTexSubImage2D(int target, int level, int dx, int dy, int x, int y, int w, int h) {
        var s = scene();
        s.command(() -> s.textures.copy(level, dx, dy, x, y, w, h));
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
    public static int glGetInteger(int name) {
        return switch (name) {
            case org.lwjgl.opengl.GL15.GL_ARRAY_BUFFER_BINDING -> scene().arrays.vertexBuffer;
            case org.lwjgl.opengl.GL15.GL_ELEMENT_ARRAY_BUFFER_BINDING -> scene().arrays.indexBuffer;
            case GL_MAX_TEXTURE_SIZE -> scene().vk.maxTextureSize;
            case GL_TEXTURE_BINDING_2D -> scene().textures.binding();
            case org.lwjgl.opengl.GL13.GL_ACTIVE_TEXTURE -> GL_TEXTURE0 + scene().unit;
            default -> 0;
        };
    }
    public static void glGetInteger(int name, IntBuffer out) {
        if (name == GL_TEXTURE_BINDING_2D || name == org.lwjgl.opengl.GL13.GL_ACTIVE_TEXTURE) {
            out.put(out.position(), glGetInteger(name));
            return;
        }
        var s = scene();
        var view = switch (name) {
            case GL_VIEWPORT -> s.view;
            case GL_SCISSOR_BOX -> s.scissor == null
                    ? new LegacyScene.View(0, 0, Display.getWidth(), Display.getHeight()) : s.scissor.box();
            default -> throw new UnsupportedOperationException("Integer query " + name);
        };
        if (view == null) view = new LegacyScene.View(0, 0, Display.getFramebufferWidth(), Display.getFramebufferHeight());
        out.slice().put(view.x()).put(view.y()).put(view.width()).put(view.height());
    }

    public static void glClear(int mask) {
        var s = scene();
        if ((mask & GL_COLOR_BUFFER_BIT) != 0) s.finishFrame();
        if (s.depthMask && (mask & GL_DEPTH_BUFFER_BIT) != 0) s.depthClears.set(s.draws.size());
    }
    public static void glClearDepth(double value) {
        if (value != 1) throw new UnsupportedOperationException("Non-default depth clear");
    }
    public static void glDepthMask(boolean value) { var s = scene(); s.command(() -> s.depthMask = value); }
    public static void glDepthFunc(int func) { var s = scene(); s.command(() -> s.depthFunc = func); }
    public static void glCullFace(int mode) { var s = scene(); s.command(() -> s.cull = mode); }
    public static void glShadeModel(int model) { var s = scene(); s.command(() -> s.shading = model); }
    public static void glNormal3f(float x, float y, float z) { var s = scene(); s.command(() -> s.world.normal.set(x,y,z,0)); }
    public static void glFlush() { /* Display.update submits the complete scene. */ }
    public static void glLogicOp(int op) {
        if (op != GL_OR_REVERSE) throw new UnsupportedOperationException("Logic operation " + op);
    }

    public static void glMultiTexCoord2f(int unit, float u, float v) {
        if (unit != GL_TEXTURE0 + 1) throw unavailable("texture unit " + unit);
        var s = scene();
        s.command(() -> { s.world.lightU = u; s.world.lightV = v; });
    }

    // Capability-gated queries must never enter native OpenGL.
    private static UnsupportedOperationException unavailable(String call) {
        return new UnsupportedOperationException(call + " is unavailable in the Vulkan preview");
    }
    public static void glBeginQuery(int target, int id) { throw unavailable("glBeginQuery"); }
    public static void glEndQuery(int target) { throw unavailable("glEndQuery"); }
    public static void glGenQueries(IntBuffer ids) { throw unavailable("glGenQueries"); }
    public static void glGetQueryObjectu(int id, int name, IntBuffer out) { throw unavailable("glGetQueryObjectu"); }
    public static void glPushClientAttrib(int mask) { var s = scene(); s.buffers.push(s, mask); }
    public static void glPopClientAttrib() { var s = scene(); s.arrays = s.buffers.pop(); }
    public static void glBindBuffer(int target, int id) { var s = scene(); s.buffers.bind(s.arrays, target, id); }
    public static void glBufferData(int target, ByteBuffer data, int usage) { var s = scene(); s.buffers.upload(s, target, data); }
    public static void glBufferData(int target, IntBuffer data, int usage) { var s = scene(); s.buffers.upload(s, target, data); }
    public static void glBufferData(int target, FloatBuffer data, int usage) { var s = scene(); s.buffers.upload(s, target, data); }
    public static int glGenBuffers() { return scene().buffers.generate(); }
    public static void glGenBuffers(IntBuffer ids) {
        for (int i = ids.position(); i < ids.limit(); i++) ids.put(i, glGenBuffers());
    }
    public static void glDeleteBuffers(int id) { var s = scene(); s.buffers.delete(s, id); }
    public static void glDeleteBuffers(IntBuffer ids) {
        for (int i = ids.position(); i < ids.limit(); i++) glDeleteBuffers(ids.get(i));
    }
    public static void glColorPointer(int size, int type, int stride, long offset) {
        var a = scene().arrays;
        a.colorId = a.pointer(stride, offset, 20, size == 4 && type == GL_UNSIGNED_BYTE);
    }
    public static void glNormalPointer(int type, int stride, long offset) {
        var a = scene().arrays;
        a.normalId = a.pointer(stride, offset, 24, type == GL_BYTE);
    }
    public static void glTexCoordPointer(int size, int type, int stride, long offset) {
        var a = scene().arrays;
        if (a.clientUnit == 0) a.uvId = a.pointer(stride, offset, 12, size == 2 && type == GL_FLOAT);
        else a.lightId = a.pointer(stride, offset, 28, size == 2 && type == GL_SHORT);
    }
    public static void glVertexPointer(int size, int type, int stride, long offset) {
        var a = scene().arrays;
        a.positionId = a.pointer(stride, offset, 0, size == 3 && type == GL_FLOAT);
    }
    public static void glDrawElements(int mode, int count, int type, long offset) {
        var s = scene();
        s.buffers.draw(s, mode, count, type, offset);
    }

    public static void glColorMaterial(int face, int mode) { scene().world.material = mode; }
    // Callers may pass heap buffers, slices or native memory. Keep their positions unchanged.
    private static Vector4f readVector(FloatBuffer value, Vector4f target) {
        int i = value.position();
        return target.set(value.get(i), value.get(i + 1), value.get(i + 2), value.get(i + 3));
    }

    public static void glFog(int name, FloatBuffer value) {
        if (name != GL_FOG_COLOR) throw unavailable("fog vector " + name);
        readVector(value, scene().world.fog);
    }
    public static void glFogf(int name, float value) {
        var w = scene().world;
        switch (name) {
            case GL_FOG_DENSITY -> w.density = value;
            case GL_FOG_START -> w.start = value;
            case GL_FOG_END -> w.end = value;
            case GL_FOG_MODE -> w.fogMode = (int)value;
            default -> throw unavailable("fog parameter " + name);
        }
    }
    public static void glFogi(int name, int value) { glFogf(name, value); }
    public static void glLight(int light, int name, FloatBuffer value) {
        var s = scene();
        int i = light - GL_LIGHT0;
        switch (name) {
            case GL_POSITION -> s.model.transform(readVector(value, s.world.direction[i])).normalize3();
            case GL_DIFFUSE -> readVector(value, s.world.diffuse[i]);
            case GL_SPECULAR, GL_AMBIENT -> {
                // R195/196 use global ambient and diffuse-only directional lights.
                if (value.get(value.position()) != 0) throw unavailable("nonzero ambient/specular");
            }
            default -> throw unavailable("light parameter " + name);
        }
    }
    public static void glLightModel(int name, FloatBuffer value) {
        if (name != GL_LIGHT_MODEL_AMBIENT) throw unavailable("light model " + name);
        readVector(value, scene().world.ambient);
    }
    public static void glLineWidth(float width) { scene().world.lineWidth = width; }
    public static void glPolygonOffset(float factor, float units) {
        var w = scene().world;
        w.factor = factor;
        w.units = units;
    }
    public static void glPopAttrib() { scene().world.pop(); }
    public static void glPushAttrib(int mask) { var s = scene(); s.world.push(s, mask); }
    public static void glTexGeni(int coord, int name, int value) {
        if (name != GL_TEXTURE_GEN_MODE) throw unavailable("texture generator " + name);
        scene().world.generators[coord - GL_S] = value;
    }
    public static void glTexGen(int coord, int name, FloatBuffer value) {
        var s = scene();
        int axis = coord - GL_S;
        var plane = readVector(value, new Vector4f());
        if (name == GL_EYE_PLANE && s.world.generators[axis] == GL_EYE_LINEAR)
            new org.joml.Matrix4f(s.model).invert().transpose().transform(plane);
        else if (name != GL_OBJECT_PLANE || s.world.generators[axis] != GL_OBJECT_LINEAR)
            throw unavailable("texture plane " + name);
        s.world.planes.setRow(axis, plane);
    }
}
