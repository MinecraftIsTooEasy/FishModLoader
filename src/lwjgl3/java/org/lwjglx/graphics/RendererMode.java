package org.lwjglx.graphics;

import org.lwjglx.vulkan.VulkanRenderer;

import java.util.Locale;

/** Startup policy. The requested mode and the active renderer can differ in auto mode. */
public enum RendererMode {
    OPENGL, AUTO, VULKAN;

    private static final String REQUEST = System.getProperty("fish.renderer", "opengl");

    private static boolean r196;

    public static void configureRelease(int release) { r196 = release == 196; }
    public static boolean isR196() { return r196; }

    public static RendererMode requested() {
        return parse(REQUEST);
    }

    public static RendererMode parse(String value) {
        return switch (value.strip().toLowerCase(Locale.ROOT)) {
            case "opengl" -> OPENGL;
            case "auto" -> AUTO;
            case "vulkan" -> VULKAN;
            default -> throw new IllegalArgumentException(
                    "Invalid fish.renderer='" + value + "'. Expected opengl, auto or vulkan.");
        };
    }

    public Renderer newRenderer() {
        return this == OPENGL ? new OpenGLRenderer() : new VulkanRenderer();
    }
}
