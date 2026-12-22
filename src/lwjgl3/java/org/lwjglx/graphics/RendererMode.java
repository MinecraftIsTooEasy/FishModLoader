package org.lwjglx.graphics;

import org.lwjglx.LWJGLException;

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

    public Renderer newRenderer() throws LWJGLException {
        return switch (this) {
            case OPENGL -> new OpenGLRenderer();
            case AUTO -> {
                System.out.println("FishLoader: Vulkan 1.4 backend not implemented yet, using OpenGL.");
                yield new OpenGLRenderer();
            }
            case VULKAN -> throw new LWJGLException(
                    "Vulkan 1.4 backend not implemented yet. Use -Dfish.renderer=opengl or auto.");
        };
    }
}
