package smoke;

import com.google.common.eventbus.Subscribe;
import net.minecraft.CraftingManager;
import net.minecraft.IRecipe;
import net.minecraft.Item;
import net.minecraft.ItemStack;
import net.minecraft.ShapedRecipes;
import net.minecraft.ShapelessRecipes;
import net.minecraft.StatList;
import net.xiaoyu233.fml.reload.event.MITEEvents;
import net.xiaoyu233.fml.reload.event.RecipeModifyEvent;
import net.xiaoyu233.fml.reload.event.RecipeRegistryEvent;
import net.xiaoyu233.fml.reload.event.recipe.RemoveRecipeModifier;
import net.xiaoyu233.fml.reload.event.recipe.ShapedRecipeModifier;
import net.xiaoyu233.fml.reload.event.recipe.ShapelessRecipeModifier;

import java.util.Arrays;
import java.util.List;

public final class RecipeProbe {
    private int registrations;
    private int modifications;

    static void verify() {
        var listener = new RecipeProbe();
        var enchantments = new EnchantmentProbe();
        MITEEvents.MITE_EVENT_BUS.register(listener);
        MITEEvents.MITE_EVENT_BUS.register(enchantments);
        try {
            // Use the same static initialization order as the dedicated server.
            StatList.nopInit();
            enchantments.checkRegistered();
            listener.checkRecipes();
        } finally {
            MITEEvents.MITE_EVENT_BUS.unregister(enchantments);
            MITEEvents.MITE_EVENT_BUS.unregister(listener);
        }
    }

    void checkRecipes() {
        if (registrations != 1 || modifications != 1) {
            throw new AssertionError("Recipe events: registrations=" + registrations + ", modifications=" + modifications);
        }
        List<?> recipes = CraftingManager.getInstance().getRecipeList();
        List<IRecipe> indexed = Arrays.asList(Item.feather.recipes).subList(0, Item.feather.num_recipes);
        check(recipes, indexed, 11, ShapedRecipes.class, 4F);
        check(recipes, indexed, 12, ShapelessRecipes.class, 5F);
        check(recipes, indexed, 13, null, 0F);
        check(recipes, indexed, 14, ShapelessRecipes.class, 6F);
    }

    @Subscribe
    public void register(RecipeRegistryEvent event) {
        registrations++;
        event.registerShapelessRecipe(output(11), false, Item.stick);
        event.registerShapelessRecipe(output(11), false, Item.paper);
        event.registerShapedRecipe(output(12), false, "a", 'a', Item.paper);
        event.registerShapelessRecipe(output(13), false, Item.stick);
        event.registerShapelessRecipe(output(14), true, Item.paper).difficulty(6F);
    }

    @Subscribe
    public void modify(RecipeModifyEvent event) {
        modifications++;
        event.addModifier(ShapedRecipeModifier.Builder.of(output(11)).pattern("a").ingredient('a', Item.stick).difficulty(4).build());
        event.addModifier(ShapelessRecipeModifier.Builder.of(output(12)).ingredient(Item.stick).difficulty(5).build());
        event.addModifier(new RemoveRecipeModifier(output(13)));
    }

    private static ItemStack output(int count) {
        return new ItemStack(Item.feather, count);
    }

    private static List<IRecipe> matching(List<?> recipes, int count) {
        return recipes.stream().map(IRecipe.class::cast).filter(recipe -> {
            ItemStack output = recipe.getRecipeOutput();
            return output != null && output.getItem() == Item.feather && output.stackSize == count;
        }).toList();
    }

    private static void check(List<?> recipes, List<IRecipe> indexed, int count, Class<?> type, float difficulty) {
        var matches = matching(recipes, count);
        if (!matches.equals(matching(indexed, count)) || matches.size() != (type == null ? 0 : 1)) {
            throw new AssertionError("Recipe count or item index mismatch for " + count + " feathers");
        }
        if (type != null && (!type.isInstance(matches.getFirst()) || matches.getFirst().getUnmodifiedDifficulty() != difficulty)) {
            throw new AssertionError("Incorrect replacement for " + count + " feathers");
        }
    }
}
