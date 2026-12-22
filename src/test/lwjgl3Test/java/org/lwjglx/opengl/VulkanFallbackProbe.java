package org.lwjglx.opengl;

import org.lwjgl.opengl.GL11;
import org.lwjglx.graphics.RendererMode;

/** Deliberately omit the bindings or the allocator to exercise both startup failure paths. */
public final class VulkanFallbackProbe {
    public static void main(String[] args) throws Exception {
        boolean partial = args.length != 0 && args[0].equals("partial");
        if ((VulkanFallbackProbe.class.getResource("/org/lwjgl/vulkan/VK.class") != null) != partial
                || VulkanFallbackProbe.class.getResource("/org/lwjgl/util/vma/Vma.class") != null)
            throw new AssertionError("Unexpected fallback test classpath");
        Display.setDisplayMode(new DisplayMode(480, 320));
        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                Display.create(new PixelFormat(), RendererMode.VULKAN);
                throw new AssertionError("Forced Vulkan unexpectedly succeeded");
            } catch (NoClassDefFoundError expected) {
                String missing = partial ? "org/lwjgl/util/vma/" : "org/lwjgl/vulkan/";
                if (!expected.getMessage().startsWith(missing)) throw expected;
                if (Display.isCreated() || Display.isCurrent()) throw new AssertionError("Partial session leaked");
            }
        }
        try {
            Display.create(new PixelFormat(), RendererMode.AUTO);
            if (!Display.isCurrent() || GL11.glGetString(GL11.GL_VERSION) == null)
                throw new AssertionError("OpenGL fallback failed");
            Display.swapBuffers();
        } finally {
            Display.destroy();
        }
        System.out.println("OpenGL fallback passed without " + (partial ? "VMA" : "Vulkan bindings"));
    }
}
