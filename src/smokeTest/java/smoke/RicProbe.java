package smoke;

import net.fabricmc.api.EnvType;
import net.minecraft.CraftingManager;
import net.minecraft.StatList;
import net.xiaoyu233.fml.FishLoader;
import net.xiaoyu233.fml.ModResourceManager;
import net.xiaoyu233.fml.relaunch.ModEntrypoints;
import net.xiaoyu233.fml.reload.event.MITEEvents;

/** Mirror the RIC game hooks without requiring RIC on the loader's compile classpath. */
final class RicProbe {
    static void verify() throws ReflectiveOperationException {
        var hooks = Class.forName("moddedmite.rustedironcore.internal.event.Hooks");
        var side = FishLoader.getEnvironmentType();
        var bus = MITEEvents.MITE_EVENT_BUS;
        var events = new RegistrationProbe();
        var early = new EnchantmentProbe();
        var late = new EnchantmentProbe();
        var recipes = new RecipeProbe();
        bus.register(events);
        bus.register(early);
        hooks.getMethod("preEntrypoints", EnvType.class).invoke(null, side);
        boolean preload = Boolean.getBoolean("probe.preload");
        events.checkPreload(preload);
        if (preload) {
            // RIC postpones craftable stats. Simulate a mod reading both registries before main.
            CraftingManager.getInstance();
            early.checkRegistered();
        }
        events.checkGameEvents(preload);

        bus.register(late);
        bus.register(recipes);
        if (FishLoader.isServer()) ModEntrypoints.initializeServer();
        else ModEntrypoints.initializeClient();
        hooks.getMethod("postEntrypoints", EnvType.class).invoke(null, side);
        StatList.nopInit();
        events.checkGameEvents(true);
        early.checkRegistered();
        late.checkRegistered();
        recipes.checkRecipes();
        if (FishLoader.getAllConfigRegistries().stream().noneMatch(config ->
                config.getPathToConfigFile().getName().equals("RustedIronCore.json"))) {
            throw new AssertionError("Missing RIC configuration");
        }
        if (!FishLoader.isServer() && !ModResourceManager.getNamespaces().contains("ric")) {
            throw new AssertionError("Missing RIC client resources");
        }
        bus.unregister(recipes);
        bus.unregister(late);
        bus.unregister(early);
        bus.unregister(events);
    }
}
