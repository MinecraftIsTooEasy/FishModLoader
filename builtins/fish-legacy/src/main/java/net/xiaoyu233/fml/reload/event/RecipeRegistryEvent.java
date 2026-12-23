package net.xiaoyu233.fml.reload.event;

import net.minecraft.ItemStack;
import net.xiaoyu233.fml.api.item.recipe.RecipesArgs;

import java.util.ArrayList;
import java.util.List;

public class RecipeRegistryEvent {

    private final List<RecipesArgs> shapedRecipes = new ArrayList<>();
    private final List<RecipesArgs> shapelessRecipe = new ArrayList<>();
    public RecipeRegistryEvent() {}

    public List<RecipesArgs> getShapedRecipes() {
        return shapedRecipes;
    }

    public List<RecipesArgs> getShapelessRecipe() {
        return shapelessRecipe;
    }

    // Keep the 3.3.1 descriptor without introducing ambiguous varargs calls.
    public RecipesArgs registerShapedRecipe(ItemStack out, boolean include, float difficulty, Object[] input) {
        return registerShapedRecipe(out, include, input).difficulty(difficulty);
    }

    public RecipesArgs registerShapedRecipe(ItemStack out, boolean include_in_lowest_crafting_difficulty_determination, Object... input){
        RecipesArgs e = new RecipesArgs(out, include_in_lowest_crafting_difficulty_determination, input);
        this.shapedRecipes.add(e);
        return e;
    }

    // Keep the 3.3.1 descriptor without introducing ambiguous varargs calls.
    public RecipesArgs registerShapelessRecipe(ItemStack out, boolean include, float difficulty, Object[] input) {
        return registerShapelessRecipe(out, include, input).difficulty(difficulty);
    }

    public RecipesArgs registerShapelessRecipe(ItemStack out, boolean include_in_lowest_crafting_difficulty_determination, Object... input){
        RecipesArgs e = new RecipesArgs(out, include_in_lowest_crafting_difficulty_determination, input);
        this.shapelessRecipe.add(e);
        return e;
    }
}
