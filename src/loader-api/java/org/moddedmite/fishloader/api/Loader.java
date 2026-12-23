package org.moddedmite.fishloader.api;

import net.fabricmc.api.EnvType;
import net.fabricmc.loader.api.MappingResolver;
import net.fabricmc.loader.api.ModContainer;
import net.xiaoyu233.fml.LifecyclePhase;
import org.moddedmite.fishloader.api.internal.LoaderAccess;

import java.util.Optional;

/** Read-only access to the running loader. Available from every mod entrypoint. */
public interface Loader {
    /** @throws IllegalStateException if called before the game loader is installed */
    static Loader getInstance() {
        return LoaderAccess.current().loader();
    }

    EnvType getEnvironmentType();

    boolean isDevelopmentEnvironment();

    LifecyclePhase getLifecyclePhase();

    /** Includes aliases provided by active mods. */
    boolean hasMod(String id);

    /** An alias resolves to the same container as its primary ID. */
    Optional<ModContainer> getModContainer(String id);

    MappingResolver getMappingResolver();
}
