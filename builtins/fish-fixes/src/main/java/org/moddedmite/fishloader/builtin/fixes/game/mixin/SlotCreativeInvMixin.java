package org.moddedmite.fishloader.builtin.fixes.game.mixin;

import net.minecraft.IInventory;
import net.minecraft.Slot;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(targets = "net.minecraft.SlotCreativeInventory")
public class SlotCreativeInvMixin extends Slot {

    public SlotCreativeInvMixin(IInventory inventory, int slot_index, int display_x, int display_y) {
        super(inventory, slot_index, display_x, display_y);
    }

    @Override
    public void setLocked(boolean locked) {

    }
}
