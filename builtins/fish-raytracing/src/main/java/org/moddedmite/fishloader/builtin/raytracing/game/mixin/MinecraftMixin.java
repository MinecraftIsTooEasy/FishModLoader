package org.moddedmite.fishloader.builtin.raytracing.game.mixin;

import net.minecraft.Minecraft;
import net.minecraft.WorldClient;
import org.moddedmite.fishloader.builtin.raytracing.game.RayTracingSession;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
public abstract class MinecraftMixin {
    @Inject(method = "loadWorld(Lnet/minecraft/WorldClient;Ljava/lang/String;)V", at = @At("HEAD"))
    private void fish$reset(WorldClient world, String message, CallbackInfo ci) {
        RayTracingSession.reset();
    }
}
