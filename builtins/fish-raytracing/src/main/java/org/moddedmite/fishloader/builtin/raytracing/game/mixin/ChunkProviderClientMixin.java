package org.moddedmite.fishloader.builtin.raytracing.game.mixin;

import net.minecraft.Chunk;
import net.minecraft.ChunkProviderClient;
import net.minecraft.World;
import org.moddedmite.fishloader.builtin.raytracing.game.RayTracingSession;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ChunkProviderClient.class)
public abstract class ChunkProviderClientMixin {
    @Shadow private World worldObj;

    @Inject(method = "loadChunk(II)Lnet/minecraft/Chunk;", at = @At("RETURN"))
    private void fish$load(int x, int z, CallbackInfoReturnable<Chunk> ci) {
        RayTracingSession.changed(worldObj, x, z, 0xffff, false);
    }

    @Inject(method = "unloadChunk(II)V", at = @At("RETURN"))
    private void fish$unload(int x, int z, CallbackInfo ci) {
        RayTracingSession.changed(worldObj, x, z, 0xffff, false);
    }
}
