package compat;

import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import org.lwjgl.util.vector.Quaternion;

/** Compiled against LWJGL 2, defined only after transformation. */
public final class LegacyInput {
    public static void verify() {
        for (String name : new String[]{"NONE", "LCONTROL", "RETURN", "A", "NUMPAD1", "LMETA"}) {
            if (!name.equals(Keyboard.getKeyName(Keyboard.getKeyIndex(name)))) throw new AssertionError(name);
        }
        if (Keyboard.getKeyIndex("A") != 30 || Keyboard.getKeyCount() < 100) throw new AssertionError();
        if (Mouse.getButtonIndex("BUTTON2") != 2 || Mouse.getDWheel() != 0) throw new AssertionError();
        Quaternion q = new Quaternion();
        if (q.w != 1) throw new AssertionError();
        q.set(1, 2, 3, 4);
        if (q.w != 4 || q.z != 3) throw new AssertionError();
    }
}
