package org.moddedmite.fishloader.builtin.probe.game.mixin;

import org.moddedmite.fishloader.builtin.probe.game.Target;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = Target.class, remap = false)
public class TargetMixin {
    @Inject(method = "active", at = @At("HEAD"), cancellable = true)
    private static void activate(CallbackInfoReturnable<Boolean> result) {
        result.setReturnValue(true);
    }
}
