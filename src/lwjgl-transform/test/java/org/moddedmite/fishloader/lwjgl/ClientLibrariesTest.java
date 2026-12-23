package org.moddedmite.fishloader.lwjgl;

import org.junit.jupiter.api.Test;

import java.net.URL;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class ClientLibrariesTest {
    private static ClassLoader missing(String... names) {
        var absent = Set.of(names);
        return new ClassLoader(null) {
            @Override
            public URL getResource(String name) {
                return absent.contains(name) ? null : ClientLibrariesTest.class.getResource("ClientLibrariesTest.class");
            }
        };
    }

    @Test
    void checksResourcesWithoutLoadingGraphicsClasses() {
        var legacy = "org/lwjgl/opengl/Display.class";
        ClientLibraries.verify(missing(legacy), "test");
        var conflict = assertThrows(IllegalStateException.class, () -> ClientLibraries.verify(missing(), "test"));
        assertTrue(conflict.getMessage().contains("Remove LWJGL 2"));
        var absent = assertThrows(IllegalStateException.class,
                () -> ClientLibraries.verify(missing(legacy, "org/lwjgl/sdl/SDLInit.class"), "test"));
        assertTrue(absent.getMessage().contains("SDLInit.class"));
        assertTrue(absent.getMessage().contains("org.moddedmite:fishloader:test:lwjgl3"));
    }
}
