package org.moddedmite.fishloader.builtin.probe.game;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.api.DedicatedServerModInitializer;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;
import net.xiaoyu233.fml.relaunch.Launch;

public final class Probe implements PreLaunchEntrypoint, ModInitializer, ClientModInitializer, DedicatedServerModInitializer {
    private static void mark(String stage) {
        if (Probe.class.getClassLoader() != Launch.knotLoader.getClassLoader()) throw new AssertionError("Expected Knot");
        Launch.blackboard.merge("builtin.calls", stage, (before, next) -> before + "," + next);
    }

    @Override public void onPreLaunch() { mark("preLaunch"); }
    @Override public void onInitialize() { mark("main"); }
    @Override public void onInitializeClient() { mark("client"); }
    @Override public void onInitializeServer() { mark("server"); }
}
