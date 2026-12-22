package org.lwjglx.util.glu;

import org.lwjgl.opengl.GL11;

import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;

public final class GLU {
    public static final float PI = (float) Math.PI;
    public static final int GLU_SMOOTH = 100000, GLU_FLAT = 100001, GLU_NONE = 100002;
    public static final int GLU_POINT = 100010, GLU_LINE = 100011, GLU_FILL = 100012, GLU_SILHOUETTE = 100013;
    public static final int GLU_OUTSIDE = 100020, GLU_INSIDE = 100021;
    public static final int GLU_VERSION = 100800, GLU_EXTENSIONS = 100801;
    public static final int GLU_INVALID_ENUM = 100900, GLU_INVALID_VALUE = 100901, GLU_OUT_OF_MEMORY = 100902;

    private GLU() {}

    public static String gluGetString(int name) { return Registry.gluGetString(name); }
    public static boolean gluCheckExtension(String name, String extensions) {
        return Registry.gluCheckExtension(name, extensions);
    }

    public static void gluOrtho2D(float left, float right, float bottom, float top) {
        GL11.glOrtho(left, right, bottom, top, -1, 1);
    }

    public static void gluLookAt(float x, float y, float z, float cx, float cy, float cz, float ux, float uy, float uz) {
        Project.gluLookAt(x, y, z, cx, cy, cz, ux, uy, uz);
    }

    public static void gluPickMatrix(float x, float y, float w, float h, IntBuffer viewport) {
        Project.gluPickMatrix(x, y, w, h, viewport.slice());
    }

    public static boolean gluProject(float x, float y, float z, FloatBuffer model, FloatBuffer projection,
                                     IntBuffer viewport, FloatBuffer result) {
        return Project.gluProject(x, y, z, model.slice(), projection.slice(), viewport.slice(), result.slice());
    }

    public static int gluBuild2DMipmaps(int target, int components, int width, int height, int format,
                                       int type, ByteBuffer pixels) {
        return MipMap.gluBuild2DMipmaps(target, components, width, height, format, type, pixels);
    }

    public static int gluScaleImage(int format, int width, int height, int type, ByteBuffer input,
                                    int outWidth, int outHeight, int outType, ByteBuffer output) {
        return MipMap.gluScaleImage(format, width, height, type, input, outWidth, outHeight, outType, output);
    }

    public static String gluErrorString(int error) {
        return switch (error) {
            case GLU_INVALID_ENUM -> "Invalid enum (glu)";
            case GLU_INVALID_VALUE -> "Invalid value (glu)";
            case GLU_OUT_OF_MEMORY -> "Out of memory (glu)";
            case GL11.GL_NO_ERROR -> "No error";
            case GL11.GL_INVALID_ENUM -> "Invalid enum";
            case GL11.GL_INVALID_VALUE -> "Invalid value";
            case GL11.GL_INVALID_OPERATION -> "Invalid operation";
            case GL11.GL_STACK_OVERFLOW -> "Stack overflow";
            case GL11.GL_STACK_UNDERFLOW -> "Stack underflow";
            case GL11.GL_OUT_OF_MEMORY -> "Out of memory";
            case 0x0506 -> "Invalid framebuffer operation";
            default -> "Unknown GL error " + error;
        };
    }

    public static void gluPerspective(float fov, float aspect, float near, float far) {
        double top = near * Math.tan(Math.toRadians(fov) * 0.5);
        GL11.glFrustum(-top * aspect, top * aspect, -top, top, near, far);
    }

    public static boolean gluUnProject(float x, float y, float z, FloatBuffer model, FloatBuffer projection,
                                       IntBuffer viewport, FloatBuffer result) {
        int v = viewport.position();
        if (viewport.get(v + 2) == 0 || viewport.get(v + 3) == 0) return false;
        // Solve (projection * model) * object = clip. OpenGL stores matrices column-major.
        double[] a = new double[4 * 5];
        for (int row = 0; row < 4; row++) {
            for (int col = 0; col < 4; col++) {
                for (int k = 0; k < 4; k++) {
                    a[row * 5 + col] += (double) projection.get(projection.position() + 4 * k + row)
                            * model.get(model.position() + 4 * col + k);
                }
            }
        }
        a[4] = 2.0 * (x - viewport.get(v)) / viewport.get(v + 2) - 1;
        a[9] = 2.0 * (y - viewport.get(v + 1)) / viewport.get(v + 3) - 1;
        a[14] = 2.0 * z - 1;
        a[19] = 1;
        for (int col = 0; col < 4; col++) {
            int pivot = col;
            for (int row = col + 1; row < 4; row++) {
                if (Math.abs(a[row * 5 + col]) > Math.abs(a[pivot * 5 + col])) pivot = row;
            }
            double divisor = a[pivot * 5 + col];
            if (divisor == 0) return false;
            for (int i = col; i < 5; i++) {
                double value = a[pivot * 5 + i];
                a[pivot * 5 + i] = a[col * 5 + i];
                a[col * 5 + i] = value / divisor;
            }
            for (int row = 0; row < 4; row++) {
                if (row == col) continue;
                double factor = a[row * 5 + col];
                for (int i = col; i < 5; i++) a[row * 5 + i] -= factor * a[col * 5 + i];
            }
        }
        if (a[19] == 0) return false;
        for (int i = 0; i < 3; i++) result.put(result.position() + i, (float) (a[i * 5 + 4] / a[19]));
        return true;
    }
}
