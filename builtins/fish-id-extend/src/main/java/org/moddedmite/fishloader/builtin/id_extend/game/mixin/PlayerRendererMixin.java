package org.moddedmite.fishloader.builtin.id_extend.game.mixin;

import net.minecraft.ItemBlock;
import net.minecraft.ItemStack;
import net.minecraft.RenderPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.Slice;

@Mixin(RenderPlayer.class)
public class PlayerRendererMixin {
    // The second renderItemIn3d call bounds the held-item check. Loom remaps this method reference.
    @Redirect(method = "renderSpecials", require = 1, allow = 1,
            at = @At(value = "FIELD", target = "Lnet/minecraft/ItemStack;itemID:I", ordinal = 0),
            slice = @Slice(from = @At(value = "INVOKE", target = "Lnet/minecraft/InventoryPlayer;getCurrentItemStack()Lnet/minecraft/ItemStack;"),
                    to = @At(value = "INVOKE", target = "Lnet/minecraft/RenderBlocks;renderItemIn3d(I)Z", ordinal = 1)))
    private int redirectGetItemId(ItemStack stack){
        if (stack.getItem() instanceof ItemBlock) return 0;
        return stack.itemID;
    }

    @Redirect(method = "renderSpecials", at = @At(value = "FIELD", target = "Lnet/minecraft/ItemStack;itemID:I", ordinal = 0), slice = @Slice(to = @At(value = "INVOKE", target = "Lnet/minecraft/AbstractClientPlayer;getCommandSenderName()Ljava/lang/String;")))
    private int redirectGetItemId1(ItemStack stack){
        if (stack.getItem() instanceof ItemBlock) return 0;
        return stack.itemID;
    }
}
