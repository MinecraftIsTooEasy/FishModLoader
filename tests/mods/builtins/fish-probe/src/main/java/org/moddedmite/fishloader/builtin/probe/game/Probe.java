package org.moddedmite.fishloader.builtin.probe.game;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.api.DedicatedServerModInitializer;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;
import net.xiaoyu233.fml.relaunch.Launch;
import org.moddedmite.fishloader.builtin.probe_support.api.Phase;

public final class Probe implements PreLaunchEntrypoint, ModInitializer, ClientModInitializer, DedicatedServerModInitializer {
    private static void mark(Phase stage) {
        if (Probe.class.getClassLoader() != Launch.knotLoader.getClassLoader()) throw new AssertionError("Expected Knot");
        if (Phase.class.getClassLoader() != ModInitializer.class.getClassLoader()) throw new AssertionError("Expected parent API");
        Launch.blackboard.merge("builtin.calls", stage.key, (before, next) -> before + "," + next);
    }

    @Override public void onPreLaunch() { mark(Phase.PRE_LAUNCH); }
    @Override public void onInitialize() { mark(Phase.MAIN); }
    @Override public void onInitializeClient() { mark(Phase.CLIENT); }
    @Override public void onInitializeServer() { mark(Phase.SERVER); }
}
