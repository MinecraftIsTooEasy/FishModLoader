package org.moddedmite.fishloader.builtin.resource.game.mixin;

import net.minecraft.ResourceLocation;
import net.xiaoyu233.fml.reload.utils.ModResourcePack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ResourceLocation.class)
public abstract class ResourceLocationMixin {
    // MITE's verifier bypasses the manager and consults only the default and MITE packs.
    @Inject(method = "exists", at = @At("HEAD"), cancellable = true)
    private void checkModPacks(CallbackInfoReturnable<Boolean> result) {
        if (ModResourcePack.contains((ResourceLocation) (Object) this)) result.setReturnValue(true);
    }
}
