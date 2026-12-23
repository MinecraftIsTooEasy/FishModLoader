package smoke;

import huix.glacier.api.registry.sync.RegistryHelperImpl;
import moddedmite.rustedironcore.api.event.Handlers;
import moddedmite.rustedironcore.api.event.events.CraftingRecipeRegisterEvent;
import moddedmite.rustedironcore.internal.event.BootstrapEventBus;
import moddedmite.rustedironcore.internal.event.Hooks;
import net.minecraft.CraftingManager;
import net.minecraft.Item;
import net.minecraft.ShapedRecipes;
import net.minecraft.ShapelessRecipes;
import net.minecraft.StatList;
import net.xiaoyu233.fml.FishLoader;
import net.xiaoyu233.fml.ModResourceManager;
import net.xiaoyu233.fml.relaunch.ModEntrypoints;
import net.xiaoyu233.fml.reload.event.MITEEvents;

import java.util.function.Consumer;

/** Compiled only for -PricJar runs. RIC itself is loaded as a mod by Knot. */
public final class RicProbe implements Runnable {
    @Override
    public void run() {
        var side = FishLoader.getEnvironmentType();
        var bus = MITEEvents.MITE_EVENT_BUS;
        if (RegistryHelperImpl.registriesGetter == null || !(bus instanceof BootstrapEventBus)) {
            throw new AssertionError("RIC preLaunch or event bus installation failed");
        }
        // Synthetic registrations must not finalize the game's event bus.
        var isolated = new BootstrapEventBus(MITEEvents.handler);
        RegistrationProbe.verify(isolated, isolated::completeBootstrap);

        var events = new RegistrationProbe();
        var early = new EnchantmentProbe();
        var late = new EnchantmentProbe();
        var recipes = new RecipeProbe();
        bus.register(events);
        bus.register(early);
        Hooks.preEntrypoints(side);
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
        Consumer<CraftingRecipeRegisterEvent> crafting = RicProbe::replaceRecipe;
        Handlers.Crafting.register(crafting);
        Hooks.postEntrypoints(side);
        StatList.nopInit();
        events.checkGameEvents(true);
        early.checkRegistered();
        late.checkRegistered();
        recipes.checkRecipes();
        RecipeProbe.check(15, ShapelessRecipes.class, 8F);
        RecipeProbe.check(16, ShapedRecipes.class, 9F);
        Handlers.Crafting.unregister(crafting);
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
        LegacyApiProbe.verify();
    }

    private static void replaceRecipe(CraftingRecipeRegisterEvent event) {
        if (!event.getVanilla().removeIf(recipe -> RecipeProbe.matches(recipe, 15))) {
            throw new AssertionError("RIC must see the recipe registered by FishLoader");
        }
        event.registerShapelessRecipe(RecipeProbe.output(15), false, Item.stick).difficulty(8F);
        event.registerShapedRecipe(RecipeProbe.output(16), false, "a", 'a', Item.stick).difficulty(9F);
    }
}
