package example;

import net.fabricmc.api.ModInitializer;
import net.minecraft.ResourceLocation;
import net.xiaoyu233.fml.FishLoader;
import net.xiaoyu233.fml.ModResourceManager;
import net.xiaoyu233.fml.relaunch.Launch;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;

public final class ExampleMod implements ModInitializer {
    @Override
    public void onInitialize() {
        var location = new ResourceLocation("example_mod", "alias.txt");
        var domain = location.getResourceDomain();
        var container = FishLoader.getModContainer(domain).orElseThrow();
        if (!FishLoader.isServer() && (!ModResourceManager.getNamespaces().contains(domain)
                || !ModResourceManager.resourceSources().contains(container))) {
            throw new AssertionError("Missing automatic resource registration for " + domain);
        }
        if (!"marker.txt".equals(location.getResourcePath())) throw new AssertionError("Mixin did not resolve alias");
        var asset = container.findPath("assets/" + domain + "/" + location.getResourcePath()).orElseThrow();
        try {
            if (!Files.readString(asset).strip().equals("example asset")) throw new AssertionError(asset);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
        if (Launch.blackboard.put("example_mod.loaded", FishLoader.getEnvironmentType().name()) != null) {
            throw new AssertionError("Duplicate example entrypoint");
        }
    }
}
