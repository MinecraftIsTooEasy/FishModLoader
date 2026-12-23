package net.xiaoyu233.fml.reload.event.recipe;

import net.minecraft.CraftingManager;
import net.minecraft.IRecipe;
import net.minecraft.Item;
import net.minecraft.ItemStack;
import net.minecraft.ShapedRecipes;
import net.minecraft.ShapelessRecipes;
import net.xiaoyu233.fml.api.item.recipe.RecipesArgs;
import net.xiaoyu233.fml.reload.event.RecipeModifyEvent;
import net.xiaoyu233.fml.reload.event.RecipeRegistryEvent;
import net.xiaoyu233.fml.reload.transform.util.CraftingManagerInvoker;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Applies collected recipe events before the game sorts the crafting list. */
public final class RecipeRegistration {
    private RecipeRegistration() {}

    public static void register(CraftingManager manager, RecipeRegistryEvent event) {
        var invoker = (CraftingManagerInvoker) manager;
        for (RecipesArgs args : event.getShapedRecipes()) {
            ShapedRecipes recipe = invoker.addRecipe(args.result, args.include_in_lowest_crafting_difficulty_determination, args.inputs);
            args.getDifficulty().ifPresent(recipe::setDifficulty);
            if (args.isExtendsNBT()) recipe.func_92100_c();
        }
        for (RecipesArgs args : event.getShapelessRecipe()) {
            ShapelessRecipes recipe = invoker.addShapelessRecipe(args.result, args.include_in_lowest_crafting_difficulty_determination, args.inputs);
            args.getDifficulty().ifPresent(recipe::setDifficulty);
            if (args.isExtendsNBT()) recipe.propagateTagCompound();
        }
    }

    public static void modify(CraftingManager manager, List<IRecipe> recipes, RecipeModifyEvent event) {
        if (event.getModifiers().isEmpty()) return;

        // Multiple recipes can match one output. Add its replacement once, after iteration.
        Set<RecipeModifier> replacements = new LinkedHashSet<>();
        for (var iterator = recipes.iterator(); iterator.hasNext();) {
            IRecipe recipe = iterator.next();
            ItemStack output = recipe.getRecipeOutput();
            if (output == null) continue;
            RecipeModifier modifier = event.getModifiers().get(new RecipeModifyEvent.ItemInfo(output));
            if (modifier == null) continue;

            iterator.remove();
            unlinkRecipe(output.getItem(), recipe);
            replacements.add(modifier);
        }

        var invoker = (CraftingManagerInvoker) manager;
        for (RecipeModifier modifier : replacements) {
            IRecipe replacement = switch (modifier.getType()) {
                case SHAPED -> invoker.addRecipe(modifier.getOutput(), modifier.isIncludeInLowestCraftingDifficultyDetermination(), modifier.toObjArgs());
                case SHAPELESS -> invoker.addShapelessRecipe(modifier.getOutput(), modifier.isIncludeInLowestCraftingDifficultyDetermination(), modifier.toObjArgs());
                case REMOVE -> null;
            };
            if (replacement != null) modifier.getCraftingDifficulty().ifPresent(replacement::setDifficulty);
        }
    }

    private static void unlinkRecipe(Item item, IRecipe recipe) {
        // MITE's RecipeHelper also records each recipe on the output item.
        for (int index = 0; index < item.num_recipes; index++) {
            if (item.recipes[index] != recipe) continue;
            System.arraycopy(item.recipes, index + 1, item.recipes, index, item.num_recipes - index - 1);
            item.recipes[--item.num_recipes] = null;
            return;
        }
    }
}
