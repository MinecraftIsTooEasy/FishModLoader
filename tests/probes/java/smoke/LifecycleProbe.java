package smoke;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.api.DedicatedServerModInitializer;
import net.fabricmc.api.ModInitializer;
import net.xiaoyu233.fml.FishLoader;
import net.xiaoyu233.fml.LifecyclePhase;
import net.xiaoyu233.fml.config.ConfigRegistry;
import net.xiaoyu233.fml.config.ConfigRoot;
import net.xiaoyu233.fml.relaunch.ModEntrypoints;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public final class LifecycleProbe implements ModInitializer, ClientModInitializer, DedicatedServerModInitializer {
    private static final List<String> calls = new ArrayList<>();

    static void verify(String side) {
        checkPhase(LifecyclePhase.READY);
        boolean server = "server".equals(side);
        expectRejected(server ? ModEntrypoints::initializeClient : ModEntrypoints::initializeServer);
        Runnable initialize = server ? ModEntrypoints::initializeServer : ModEntrypoints::initializeClient;
        initialize.run();
        checkPhase(LifecyclePhase.INITIALIZED);
        expectRejected(initialize);
        checkCalls(List.of("create", "reload", "main", side));
    }

    static void checkCalls(List<String> expected) {
        if (!calls.equals(expected)) {
            throw new AssertionError("Unexpected entrypoint order " + calls);
        }
    }

    static void checkPhase(LifecyclePhase expected) {
        if (FishLoader.getLifecyclePhase() != expected) {
            throw new AssertionError("Expected " + expected + ", got " + FishLoader.getLifecyclePhase());
        }
    }

    static void expectRejected(Runnable action) {
        var before = FishLoader.getLifecyclePhase();
        try {
            action.run();
            throw new AssertionError("Unexpected initialization during " + before);
        } catch (IllegalStateException expected) {
            checkPhase(before);
        }
    }

    @Override
    public Optional<ConfigRegistry> createConfig() {
        checkPhase(LifecyclePhase.MAIN);
        calls.add("create");
        var config = new ConfigRegistry(ConfigRoot.create(1), new File("probe.json"));
        return Optional.of(config.setReloadRun(() -> {
            checkPhase(LifecyclePhase.MAIN);
            if (!FishLoader.getAllConfigRegistries().contains(config)) throw new AssertionError("Config not registered");
            calls.add("reload");
        }));
    }

    @Override
    public void onInitialize() {
        checkPhase(LifecyclePhase.MAIN);
        expectRejected(FishLoader.isServer() ? ModEntrypoints::initializeServer : ModEntrypoints::initializeClient);
        if (Boolean.getBoolean("probe.builtin")
                && !"preLaunch,main".equals(net.xiaoyu233.fml.relaunch.Launch.blackboard.get("builtin.calls"))) {
            throw new AssertionError("Builtin main did not run before external main");
        }
        calls.add("main");
    }

    @Override
    public void onInitializeClient() {
        checkPhase(LifecyclePhase.CLIENT);
        calls.add("client");
    }

    @Override
    public void onInitializeServer() {
        checkPhase(LifecyclePhase.SERVER);
        calls.add("server");
    }
}
