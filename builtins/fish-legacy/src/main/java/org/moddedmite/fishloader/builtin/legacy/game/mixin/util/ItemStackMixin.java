package org.moddedmite.fishloader.builtin.legacy.game.mixin.util;

import net.minecraft.Item;
import net.minecraft.ItemBlock;
import net.minecraft.ItemStack;
import net.xiaoyu233.fml.api.block.IBlock;
import net.xiaoyu233.fml.api.item.IItem;
import net.xiaoyu233.fml.api.item.IItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(ItemStack.class)
public class ItemStackMixin implements IItemStack {
    @Shadow public int itemID;

    @Override
    public String getNamespace() {
        if (itemID < 0 || itemID >= Item.itemsList.length) return "Minecraft";
        Item item = Item.itemsList[itemID];
        if (item instanceof ItemBlock block) return ((IBlock) block.getBlock()).getNamespace();
        return item == null ? "Minecraft" : ((IItem) item).getNamespace();
    }
}
