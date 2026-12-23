package org.moddedmite.fishloader.api.internal;

import net.fabricmc.api.EnvType;
import net.fabricmc.loader.api.MappingResolver;
import net.fabricmc.loader.api.ModContainer;
import net.xiaoyu233.fml.FishLoader;
import net.xiaoyu233.fml.LifecyclePhase;
import org.moddedmite.fishloader.api.Loader;

import java.util.Optional;

/** Query live state, including the registry installed after discovery. */
public enum RuntimeLoader implements Loader {
    INSTANCE;

    @Override
    public EnvType getEnvironmentType() { return FishLoader.getEnvironmentType(); }

    @Override
    public boolean isDevelopmentEnvironment() { return FishLoader.isDevelopmentEnvironment(); }

    @Override
    public LifecyclePhase getLifecyclePhase() { return FishLoader.getLifecyclePhase(); }

    @Override
    public boolean hasMod(String id) { return FishLoader.hasMod(id); }

    @Override
    public Optional<ModContainer> getModContainer(String id) { return FishLoader.getModContainer(id); }

    @Override
    public MappingResolver getMappingResolver() { return FishLoader.getMappingResolver(); }
}
