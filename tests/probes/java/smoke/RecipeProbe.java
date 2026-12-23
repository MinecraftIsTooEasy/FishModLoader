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
            check(15, ShapedRecipes.class, 7F);
        } finally {
            MITEEvents.MITE_EVENT_BUS.unregister(enchantments);
            MITEEvents.MITE_EVENT_BUS.unregister(listener);
        }
    }

    void checkRecipes() {
        if (registrations != 1 || modifications != 1) {
            throw new AssertionError("Recipe events: registrations=" + registrations + ", modifications=" + modifications);
        }
        check(11, ShapedRecipes.class, 4F);
        check(12, ShapelessRecipes.class, 5F);
        check(13, null, 0F);
        check(14, ShapelessRecipes.class, 6F);
        check(17, null, 0F);
    }

    @Subscribe
    public void register(RecipeRegistryEvent event) {
        registrations++;
        event.registerShapelessRecipe(output(11), false, Item.stick);
        event.registerShapelessRecipe(output(11), false, Item.paper);
        event.registerShapedRecipe(output(12), false, "a", 'a', Item.paper);
        event.registerShapelessRecipe(output(13), false, Item.stick);
        event.registerShapelessRecipe(output(14), true, Item.paper).difficulty(6F);
        event.registerShapedRecipe(output(15), false, "a", 'a', Item.paper).difficulty(7F);
        event.registerShapelessRecipe(output(17), false, Item.stick);
    }

    @Subscribe
    public void modify(RecipeModifyEvent event) {
        modifications++;
        event.addModifier(ShapedRecipeModifier.Builder.of(output(11)).pattern("a").ingredient('a', Item.stick).difficulty(4).build());
        event.addModifier(ShapelessRecipeModifier.Builder.of(output(12)).ingredient(Item.stick).difficulty(5).build());
        event.addModifier(new RemoveRecipeModifier(output(13)));
        // Older mods supply the key directly and use the no-argument removal modifier.
        event.getModifiers().put(new RecipeModifyEvent.ItemInfo(Item.feather, 17, 0), new RemoveRecipeModifier());
    }

    static ItemStack output(int count) {
        return new ItemStack(Item.feather, count);
    }

    static boolean matches(IRecipe recipe, int count) {
        ItemStack output = recipe.getRecipeOutput();
        return output != null && output.getItem() == Item.feather && output.stackSize == count;
    }

    static void check(int count, Class<?> type, float difficulty) {
        List<?> recipes = CraftingManager.getInstance().getRecipeList();
        var matches = recipes.stream().map(IRecipe.class::cast).filter(recipe -> matches(recipe, count)).toList();
        var indexed = Arrays.stream(Item.feather.recipes, 0, Item.feather.num_recipes)
                .filter(recipe -> matches(recipe, count)).toList();
        if (matches.size() != (type == null ? 0 : 1) || matches.size() != indexed.size()) {
            throw new AssertionError(count + " feathers: recipes=" + matches.size() + ", indexed=" + indexed.size());
        }
        if (type != null && (matches.getFirst() != indexed.getFirst() || !type.isInstance(matches.getFirst())
                || matches.getFirst().getUnmodifiedDifficulty() != difficulty)) {
            throw new AssertionError("Incorrect replacement for " + count + " feathers");
        }
    }
}
