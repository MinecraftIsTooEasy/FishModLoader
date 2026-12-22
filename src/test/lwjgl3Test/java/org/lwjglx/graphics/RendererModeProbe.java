package org.lwjglx.graphics;

import org.lwjglx.LWJGLException;
import org.lwjglx.opengl.Display;

/** Runs without SDL natives. A forced, unavailable backend must fail before creating a window. */
public final class RendererModeProbe {
    public static void main(String[] args) throws Exception {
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
             var auto = RendererMode.parse("AUTO").forGame().newRenderer()) {
            if (!(gl instanceof OpenGLRenderer) || !(auto instanceof OpenGLRenderer)) {
                throw new AssertionError("Expected OpenGL in both modes");
            }
        }
        // MITE retries Display.create after a failure. The original forced mode must survive.
        System.setProperty("fish.renderer", "opengl");
        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                Display.create();
                throw new AssertionError("Forced Vulkan silently fell back");
            } catch (LWJGLException expected) {
                if (!expected.getMessage().contains("Vulkan 1.4")) throw expected;
            }
            if (Display.isCreated() || Display.isCurrent()) throw new AssertionError("Renderer leaked");
        }
        System.out.println("Renderer policy, retry and Vulkan library checks passed");
    }
}
