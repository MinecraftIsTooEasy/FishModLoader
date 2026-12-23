package net.xiaoyu233.fml.reload.event.recipe;

import net.minecraft.ItemStack;

import java.util.Objects;
import java.util.Optional;

public class RemoveRecipeModifier implements RecipeModifier {
    private final ItemStack output;

    /** For callers that supply the output key directly in RecipeModifyEvent.getModifiers(). */
    public RemoveRecipeModifier() {
        this.output = null;
    }

    public RemoveRecipeModifier(ItemStack output) {
        this.output = Objects.requireNonNull(output, "output");
    }

    @Override
    public ItemStack getOutput() {
        return output;
    }

    @Override
    public Object[] toObjArgs() {
        return new Object[0];
    }

    @Override
    public RecipeType getType() {
        return RecipeType.REMOVE;
    }

    @Override
    public boolean isIncludeInLowestCraftingDifficultyDetermination() {
        return false;
    }

    @Override
    public Optional<Float> getCraftingDifficulty() {
        return Optional.empty();
    }
}
