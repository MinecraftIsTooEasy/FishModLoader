package org.moddedmite.fishloader.lwjgl;

/** Check the client runtime before mapping without initializing graphics or audio. */
public final class ClientLibraries {
    private ClientLibraries() {}

    public static void verify(ClassLoader loader, String version) {
        if (loader.getResource("org/lwjgl/opengl/Display.class") != null) {
            throw new IllegalStateException("Remove LWJGL 2 from the client classpath. FishLoader requires LWJGL 3 and SDL3.");
        }
        for (String resource : new String[]{"org/lwjglx/opengl/Display.class", "org/lwjgl/Version.class",
                "org/lwjgl/sdl/SDLInit.class", "org/lwjgl/opengl/GL.class", "org/lwjgl/openal/AL.class"}) {
            if (loader.getResource(resource) == null) {
                throw new IllegalStateException("Missing " + resource + ". Install org.moddedmite:fishloader:" + version
                        + ":lwjgl3 and the client libraries listed in META-INF/fishloader/runtime.json.");
            }
        }
    }
}
