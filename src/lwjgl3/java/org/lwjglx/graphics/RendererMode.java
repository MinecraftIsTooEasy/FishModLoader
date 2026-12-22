package org.lwjglx.graphics;

import org.lwjglx.LWJGLException;
import org.lwjglx.vulkan.VulkanRenderer;

import java.util.Locale;

/** Startup policy. The requested mode and the active renderer can differ in auto mode. */
public enum RendererMode {
    OPENGL, AUTO, VULKAN;

    private static final String REQUEST = System.getProperty("fish.renderer", "opengl");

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

    /** Isolated menu and world previews opt in explicitly. */
    public RendererMode forGame() throws LWJGLException {
        if (this == VULKAN && (Boolean.getBoolean("fish.vulkan.menu") || Boolean.getBoolean("fish.vulkan.world"))) return VULKAN;
        if (this == VULKAN) throw new LWJGLException(
                "Vulkan 1.4 world rendering is experimental. Use runVulkanWorld or -Dfish.renderer=opengl.");
        if (this == AUTO) System.out.println("FishLoader: legacy game rendering requires OpenGL for now.");
        return OPENGL;
    }

    public Renderer newRenderer() {
        return this == OPENGL ? new OpenGLRenderer() : new VulkanRenderer();
    }
}
