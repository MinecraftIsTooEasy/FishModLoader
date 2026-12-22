package compat;

import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import org.lwjgl.util.vector.Quaternion;
import org.lwjgl.util.vector.Matrix4f;
import org.lwjgl.util.vector.Vector3f;
import org.lwjgl.util.vector.Vector4f;

/** Compiled against LWJGL 2, defined only after transformation. */
public final class LegacyInput {
    public static void verify() throws Exception {
        var mode = new org.lwjgl.opengl.DisplayMode(640, 480);
        var format = new org.lwjgl.opengl.PixelFormat(8, 24, 8).withSamples(4);
        if (mode.isFullscreenCapable() || format.getSamples() != 4 || format.getDepthBits() != 24)
            throw new AssertionError("Legacy display descriptors");
        try {
            org.lwjgl.opengl.Display.create(format);
            throw new AssertionError("Mod must not create the main window");
        } catch (org.lwjgl.LWJGLException expected) {
            org.lwjgl.opengl.Display.destroy();
        }
        for (String name : new String[]{"NONE", "LCONTROL", "RETURN", "A", "NUMPAD1", "LMETA"}) {
            if (!name.equals(Keyboard.getKeyName(Keyboard.getKeyIndex(name)))) throw new AssertionError(name);
        }
        if (Keyboard.getKeyIndex("A") != 30 || Keyboard.getKeyCount() < 100) throw new AssertionError();
        if (Mouse.getButtonIndex("BUTTON2") != 2 || Mouse.getDWheel() != 0) throw new AssertionError();
        var m = new Matrix4f().translate(new Vector3f(2, 3, 5));
        var point = Matrix4f.transform(m, new Vector4f(1, 2, 3, 1), null);
        if (point.x != 3 || point.y != 5 || point.z != 8) throw new AssertionError("Matrix translation");
        var inverse = Matrix4f.invert(m, null);
        Matrix4f.transform(inverse, point, point);
        if (point.x != 1 || point.y != 2 || point.z != 3) throw new AssertionError("Matrix inversion");
        Quaternion q = new Quaternion();
        if (q.w != 1) throw new AssertionError();
        q.set(1, 2, 3, 4);
        if (q.w != 4 || q.z != 3) throw new AssertionError();
    }
}
