package org.lwjglx.vulkan;

import org.lwjglx.vulkan.LegacyScene.Scissor;
import org.lwjglx.vulkan.LegacyScene.View;

/** RIC's achievement tree uses logical window coordinates, including on Retina displays. */
public final class ScissorProbe {
    public static void verify() throws ReflectiveOperationException {
        LegacyGL.class.getMethod("glScissor", int.class, int.class, int.class, int.class);
        var box = new View(12, 20, 300, 150);
        var retina = Scissor.window(box, 854, 480, 1708, 960);
        if (!retina.box().equals(box) || !retina.clip().equals(new View(24, 620, 600, 300)))
            throw new AssertionError("Incorrect HiDPI scissor " + retina);
        var partial = Scissor.window(new View(-5, 40, 20, 30), 100, 50, 150, 75);
        if (!partial.clip().equals(new View(0, 0, 23, 15)))
            throw new AssertionError("Scissor escaped framebuffer " + partial);
        var outside = Scissor.window(new View(101, 0, Integer.MAX_VALUE, 50), 100, 50, 100, 50);
        if (outside.clip().width() != 0) throw new AssertionError("Visible offscreen scissor " + outside);
    }
}
