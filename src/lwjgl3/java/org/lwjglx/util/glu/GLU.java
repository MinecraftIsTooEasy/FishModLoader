package org.lwjglx.util.glu;

import org.lwjgl.opengl.GL11;

import java.nio.FloatBuffer;
import java.nio.IntBuffer;

public final class GLU {
    private GLU() {}

    public static String gluErrorString(int error) {
        return switch (error) {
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
