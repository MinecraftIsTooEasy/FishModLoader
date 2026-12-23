package org.lwjglx.graphics;

import org.lwjglx.vulkan.VulkanRenderer;

/** Runs without SDL natives. Verify policy selection before opening a window. */
public final class RendererModeProbe {
    public static void main(String[] args) throws Exception {
        org.lwjglx.vulkan.TerrainProbe.verify();
        org.lwjglx.vulkan.ScissorProbe.verify();
        for (String name : new String[]{"org.lwjgl.vulkan.VK14", "org.lwjgl.util.vma.Vma", "org.joml.Matrix4f"}) {
            Class.forName(name, false, RendererModeProbe.class.getClassLoader());
        }
        if (RendererMode.requested() != RendererMode.VULKAN) throw new AssertionError("Lost startup mode");
        for (String value : new String[]{"", "vk", "Open GL"}) {
            try {
                RendererMode.parse(value);
                throw new AssertionError("Accepted invalid renderer: " + value);
            } catch (IllegalArgumentException expected) {
                if (!expected.getMessage().contains("fish.renderer")) throw expected;
            }
        }
        try (var gl = RendererMode.parse(" OpenGL ").newRenderer();
             var auto = RendererMode.parse("AUTO").newRenderer()) {
            if (!(gl instanceof OpenGLRenderer) || !(auto instanceof VulkanRenderer)) {
                throw new AssertionError("Incorrect startup renderer");
            }
        }
        // MITE retries Display.create after a failure. The original forced mode must survive.
        System.setProperty("fish.renderer", "opengl");
        if (RendererMode.requested() != RendererMode.VULKAN) throw new AssertionError("Forced mode changed");
        System.out.println("Renderer policy, retry and Vulkan library checks passed");
    }
}
