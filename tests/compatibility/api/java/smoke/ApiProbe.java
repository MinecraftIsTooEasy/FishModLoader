package smoke;

import net.fabricmc.api.ModInitializer;
import net.xiaoyu233.fml.LifecyclePhase;
import net.xiaoyu233.fml.config.ModConfig;
import org.moddedmite.fishloader.api.Loader;

import java.util.Optional;

/** Compiled only against the public project and installed as an external entrypoint. */
public final class ApiProbe implements ModInitializer {
    private boolean configured;

    @Override
    public Optional<ModConfig> createModConfig() {
        return Optional.of(ModConfig.create("api-probe.json", 1).onReload(() -> configured = true));
    }

    @Override
    public void onInitialize() {
        Loader loader = Loader.getInstance();
        var container = loader.getModContainer("fishloader").orElseThrow();
        if (!configured || loader.getLifecyclePhase() != LifecyclePhase.MAIN
                || !loader.hasMod("fishloader_lifecycle_probe")
                || loader.getModContainer("fishmodloader").orElseThrow() != container
                || loader.getMappingResolver().getCurrentRuntimeNamespace().isBlank()
                || getClass().getClassLoader() == Loader.class.getClassLoader()) {
            throw new AssertionError("Inconsistent public loader API");
        }
        System.out.println("Public API verified on " + loader.getEnvironmentType());
    }
}
