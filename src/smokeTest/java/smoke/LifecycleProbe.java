package smoke;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.api.DedicatedServerModInitializer;
import net.fabricmc.api.ModInitializer;
import net.xiaoyu233.fml.FishLoader;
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
        if ("server".equals(side)) ModEntrypoints.initializeServer();
        else ModEntrypoints.initializeClient();

        if (!calls.equals(List.of("create", "reload", "main", side))) {
            throw new AssertionError("Unexpected entrypoint order " + calls);
        }
    }

    @Override
    public Optional<ConfigRegistry> createConfig() {
        calls.add("create");
        var config = new ConfigRegistry(ConfigRoot.create(1), new File("probe.json"));
        return Optional.of(config.setReloadRun(() -> {
            if (!FishLoader.getAllConfigRegistries().contains(config)) throw new AssertionError("Config not registered");
            calls.add("reload");
        }));
    }

    @Override
    public void onInitialize() {
        calls.add("main");
    }

    @Override
    public void onInitializeClient() {
        calls.add("client");
    }

    @Override
    public void onInitializeServer() {
        calls.add("server");
    }
}
