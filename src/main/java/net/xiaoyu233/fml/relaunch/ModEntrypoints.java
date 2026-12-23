package net.xiaoyu233.fml.relaunch;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.api.DedicatedServerModInitializer;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;
import net.xiaoyu233.fml.FishLoader;
import net.xiaoyu233.fml.LifecyclePhase;

import java.util.concurrent.atomic.AtomicReference;

/** Only guard loader-owned calls. Mods may invoke their own entrypoint keys repeatedly. */
public final class ModEntrypoints {
    private static final AtomicReference<LifecyclePhase> phase = new AtomicReference<>(LifecyclePhase.NEW);

    private ModEntrypoints() {}

    public static LifecyclePhase getPhase() {
        return phase.get();
    }

    static void discovered() {
        transition(LifecyclePhase.NEW, LifecyclePhase.DISCOVERED);
    }

    static void preLaunch(Runnable finishTransformers) {
        transition(LifecyclePhase.DISCOVERED, LifecyclePhase.PRE_LAUNCH);
        runPhase(LifecyclePhase.PRE_LAUNCH, () -> {
            FishLoader.invokeEntrypoints("preLaunch", PreLaunchEntrypoint.class, PreLaunchEntrypoint::onPreLaunch);
            // Only bundled modules can finalize shared builders after all mod callbacks.
            for (var hook : FishLoader.getEntrypointContainers("fishloader:finishTransformers", Runnable.class)) {
                if ("builtin".equals(hook.getProvider().getMetadata().getType())) hook.getEntrypoint().run();
            }
            finishTransformers.run();
        });
        phase.set(LifecyclePhase.READY);
    }

    public static void initializeClient() {
        initialize(LifecyclePhase.CLIENT, () ->
                FishLoader.invokeEntrypoints("client", ClientModInitializer.class, ClientModInitializer::onInitializeClient));
    }

    public static void initializeServer() {
        initialize(LifecyclePhase.SERVER, () ->
                FishLoader.invokeEntrypoints("server", DedicatedServerModInitializer.class, DedicatedServerModInitializer::onInitializeServer));
    }

    private static void initialize(LifecyclePhase side, Runnable initializer) {
        if (FishLoader.isServer() != (side == LifecyclePhase.SERVER)) {
            throw new IllegalStateException("Cannot initialize " + side + " on " + FishLoader.getEnvironmentType());
        }
        transition(LifecyclePhase.READY, LifecyclePhase.MAIN);
        StartupProfiler.mark("gameBeforeMain");
        runPhase(LifecyclePhase.MAIN, ModEntrypoints::initializeCommon);
        StartupProfiler.mark("main");
        phase.set(side);
        runPhase(side, initializer);
        phase.set(LifecyclePhase.INITIALIZED);
        StartupProfiler.mark(side.name());
        StartupProfiler.finish("INITIALIZED");
    }

    private static void transition(LifecyclePhase expected, LifecyclePhase next) {
        LifecyclePhase current = phase.compareAndExchange(expected, next);
        if (current != expected) {
            throw new IllegalStateException("Cannot enter " + next + " during " + current + ", expected " + expected);
        }
    }

    private static void runPhase(LifecyclePhase current, Runnable action) {
        long start = System.nanoTime();
        try {
            action.run();
        } catch (RuntimeException | Error failure) {
            phase.set(LifecyclePhase.FAILED);
            StartupProfiler.mark(current.name());
            StartupProfiler.finish("FAILED");
            throw failure;
        } finally {
            FishLoader.LOGGER.debug("Entrypoint phase {} took {} µs", current, (System.nanoTime() - start) / 1000);
        }
    }

    private static void initializeCommon() {
        FishLoader.invokeEntrypoints("main", ModInitializer.class, mod -> {
            mod.createModConfig().ifPresentOrElse(config -> config.register(), () -> mod.createConfig().ifPresent(config -> {
                FishLoader.addConfigRegistry(config);
                config.reloadConfig();
            }));
            mod.onInitialize();
        });
    }
}
