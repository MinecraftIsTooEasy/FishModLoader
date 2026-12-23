package org.moddedmite.fishloader.api.internal;

import org.moddedmite.fishloader.api.Loader;

import java.util.Objects;

/** Internal link installed by launch before discovery. Never use a mod's context loader. */
public record LoaderAccess(Loader loader, ClassLoader gameLoader) {
    private static volatile LoaderAccess instance;

    public static synchronized void install(Loader loader, ClassLoader gameLoader) {
        if (instance == null) {
            instance = new LoaderAccess(Objects.requireNonNull(loader), Objects.requireNonNull(gameLoader));
        } else if (instance.loader != loader || instance.gameLoader != gameLoader) {
            throw new IllegalStateException("A different FishLoader runtime is already installed");
        }
    }

    public static LoaderAccess current() {
        LoaderAccess access = instance;
        if (access == null) throw new IllegalStateException("FishLoader has not started");
        return access;
    }
}
