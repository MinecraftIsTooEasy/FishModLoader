package net.xiaoyu233.fml.reload.transform.registry;

import net.minecraft.*;
import net.xiaoyu233.fml.api.item.recipe.RecipesArgs;
import net.xiaoyu233.fml.reload.event.*;
import net.xiaoyu233.fml.reload.event.recipe.RecipeModifier;
import net.xiaoyu233.fml.reload.transform.util.CraftingManagerInvoker;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

@Mixin(CraftingManager.class)
public abstract class ItemBlockRecipeRegistryMixin {
    @Shadow public abstract ShapelessRecipes addShapelessRecipe(ItemStack par1ItemStack, boolean include_in_lowest_crafting_difficulty_determination, Object... par2ArrayOfObj);

    @Shadow public abstract ShapedRecipes addRecipe(ItemStack par1ItemStack, boolean include_in_lowest_crafting_difficulty_determination, Object... par2ArrayOfObj);

    @Redirect(method = "<init>",
            at = @At(value = "INVOKE",target = "Lnet/minecraft/RecipesMITE;addCraftingRecipes(Lnet/minecraft/CraftingManager;)V"))
    private void injectRegisterRecipes(CraftingManager crafters) {
        MITEEvents.MITE_EVENT_BUS.post(new ItemRegistryEvent());
        MITEEvents.MITE_EVENT_BUS.post(new BlockRegistryEvent());
        MITEEvents.MITE_EVENT_BUS.post(new AchievementRegistryEvent());
        RecipeRegistryEvent event = new RecipeRegistryEvent();
        MITEEvents.MITE_EVENT_BUS.post(event);
        RecipesMITE.addCraftingRecipes(crafters);
        for (RecipesArgs args : event.getShapedRecipes()) {
            ShapedRecipes shapedRecipes = ((CraftingManagerInvoker) crafters).addRecipe(args.result, args.include_in_lowest_crafting_difficulty_determination, args.inputs);
            args.getDifficulty().ifPresent(shapedRecipes::setDifficulty);
            if (args.isExtendsNBT()){
                shapedRecipes.func_92100_c();
            }
        }
        for (RecipesArgs args : event.getShapelessRecipe()) {
            ShapelessRecipes shapelessRecipes = ((CraftingManagerInvoker) crafters).addShapelessRecipe(args.result, args.include_in_lowest_crafting_difficulty_determination, args.inputs);
            args.getDifficulty().ifPresent(shapelessRecipes::setDifficulty);
            if (args.isExtendsNBT()){
                shapelessRecipes.propagateTagCompound();
            }
        }
    }

    @Redirect(method = "<init>", at = @At(value = "INVOKE", target = "Ljava/util/Collections;sort(Ljava/util/List;Ljava/util/Comparator;)V"))
    private void injectApplyModifier(List<IRecipe> list, Comparator<IRecipe> comparator){
        RecipeModifyEvent event = new RecipeModifyEvent();
        MITEEvents.MITE_EVENT_BUS.post(event);
        // addRecipe appends to this same list. Finish removing originals before adding replacements.
        Set<RecipeModifier> replacements = new LinkedHashSet<>();
        if (!event.getModifiers().isEmpty()) {
            for (var iterator = list.iterator(); iterator.hasNext();) {
                IRecipe recipe = iterator.next();
                ItemStack output = recipe.getRecipeOutput();
                if (output == null) continue;
                Item item = output.getItem();
                var key = new RecipeModifyEvent.ItemInfo(item, output.stackSize, output.getItemSubtype());
                RecipeModifier modifier = event.getModifiers().get(key);
                if (modifier == null) continue;

                iterator.remove();
                fishloader$unlinkRecipe(item, recipe);
                replacements.add(modifier);
            }
        }

        for (RecipeModifier modifier : replacements) {
            IRecipe replacement = switch (modifier.getType()) {
                case SHAPED -> addRecipe(modifier.getOutput(), modifier.isIncludeInLowestCraftingDifficultyDetermination(), modifier.toObjArgs());
                case SHAPELESS -> addShapelessRecipe(modifier.getOutput(), modifier.isIncludeInLowestCraftingDifficultyDetermination(), modifier.toObjArgs());
                case REMOVE -> null;
            };
            if (replacement != null) modifier.getCraftingDifficulty().ifPresent(replacement::setDifficulty);
        }
        Collections.sort(list, comparator);
    }

    @Unique
    private static void fishloader$unlinkRecipe(Item item, IRecipe recipe) {
        // MITE's RecipeHelper also records each recipe on the output item.
        for (int index = 0; index < item.num_recipes; index++) {
            if (item.recipes[index] != recipe) continue;
            System.arraycopy(item.recipes, index + 1, item.recipes, index, item.num_recipes - index - 1);
            item.recipes[--item.num_recipes] = null;
            return;
        }
    }
}
