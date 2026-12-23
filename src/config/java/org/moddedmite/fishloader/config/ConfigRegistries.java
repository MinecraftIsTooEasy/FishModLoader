package org.moddedmite.fishloader.config;

import net.xiaoyu233.fml.config.ConfigRegistry;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Shared by ModConfig and the legacy registration and editor APIs. */
@SuppressWarnings("deprecation")
public final class ConfigRegistries {
    private static final List<ConfigRegistry> registries = new ArrayList<>();

    private ConfigRegistries() {}

    public static synchronized void add(ConfigRegistry registry) {
        Path path = normalizedPath(registry);
        for (ConfigRegistry existing : registries) {
            if (existing.equals(registry)) return;
            if (normalizedPath(existing).equals(path)) {
                throw new IllegalArgumentException("Two configuration schemas target " + path);
            }
        }
        registries.add(registry);
    }

    private static Path normalizedPath(ConfigRegistry registry) {
        return registry.getPathToConfigFile().toPath().toAbsolutePath().normalize();
    }

    public static synchronized List<ConfigRegistry> snapshot() {
        return List.copyOf(registries);
    }

    public static void reloadAll() {
        // Mod callbacks can register more configs while a reload is in progress.
        for (ConfigRegistry registry : snapshot()) registry.reloadConfig();
    }
}
