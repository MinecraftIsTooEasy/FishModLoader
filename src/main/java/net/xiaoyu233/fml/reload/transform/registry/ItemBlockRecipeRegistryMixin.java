package net.xiaoyu233.fml.reload.transform.registry;

import net.minecraft.CraftingManager;
import net.minecraft.IRecipe;
import net.minecraft.RecipesMITE;
import net.xiaoyu233.fml.reload.event.AchievementRegistryEvent;
import net.xiaoyu233.fml.reload.event.BlockRegistryEvent;
import net.xiaoyu233.fml.reload.event.ItemRegistryEvent;
import net.xiaoyu233.fml.reload.event.MITEEvents;
import net.xiaoyu233.fml.reload.event.RecipeModifyEvent;
import net.xiaoyu233.fml.reload.event.RecipeRegistryEvent;
import net.xiaoyu233.fml.reload.event.recipe.RecipeRegistration;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.Collections;
import java.util.Comparator;
import java.util.List;

@Mixin(CraftingManager.class)
public abstract class ItemBlockRecipeRegistryMixin {
    @Redirect(method = "<init>",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/RecipesMITE;addCraftingRecipes(Lnet/minecraft/CraftingManager;)V"))
    private void injectRegisterRecipes(CraftingManager manager) {
        MITEEvents.MITE_EVENT_BUS.post(new ItemRegistryEvent());
        MITEEvents.MITE_EVENT_BUS.post(new BlockRegistryEvent());
        MITEEvents.MITE_EVENT_BUS.post(new AchievementRegistryEvent());
        RecipeRegistryEvent event = new RecipeRegistryEvent();
        MITEEvents.MITE_EVENT_BUS.post(event);
        RecipesMITE.addCraftingRecipes(manager);
        RecipeRegistration.register(manager, event);
    }

    @Redirect(method = "<init>",
            at = @At(value = "INVOKE", target = "Ljava/util/Collections;sort(Ljava/util/List;Ljava/util/Comparator;)V"))
    private void injectApplyModifier(List<IRecipe> list, Comparator<IRecipe> comparator) {
        RecipeModifyEvent event = new RecipeModifyEvent();
        MITEEvents.MITE_EVENT_BUS.post(event);
        RecipeRegistration.modify((CraftingManager) (Object) this, list, event);
        Collections.sort(list, comparator);
    }
}
