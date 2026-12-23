package org.moddedmite.fishloader.builtin.raytracing.game.mixin;

import net.minecraft.Chunk;
import net.minecraft.World;
import org.moddedmite.fishloader.builtin.raytracing.game.RayTracingSession;
import org.moddedmite.fishloader.builtin.raytracing.game.ReceivedSections;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Chunk.class)
public abstract class ChunkMixin implements ReceivedSections {
    @Shadow public World worldObj;
    @Shadow @Final public int xPosition;
    @Shadow @Final public int zPosition;
    @Unique private volatile int fish$receivedMask;

    @Override public boolean fish$received(int section) {
        return (fish$receivedMask & 1 << section) != 0;
    }

    @Inject(method = "fillChunk([BIIZ)V", at = @At("RETURN"), expect = 1)
    private void fish$fill(byte[] data, int mask, int high, boolean full, CallbackInfo ci) {
        if (!worldObj.isRemote || !RayTracingSession.GRID) return;
        fish$receivedMask |= full ? 0xffff : mask;
        RayTracingSession.changed(worldObj, xPosition, zPosition, full ? 0xffff : mask | high, false);
    }

    @Inject(method = "setBlockIDWithMetadata(IIIIII)Z", at = @At("RETURN"))
    private void fish$block(int x, int y, int z, int id, int metadata, int flags, CallbackInfoReturnable<Boolean> ci) {
        if (worldObj.isRemote && ci.getReturnValueZ()) fish$edit(x, y, z);
    }

    @Inject(method = "setBlockMetadata(IIII)Z", at = @At("RETURN"))
    private void fish$metadata(int x, int y, int z, int metadata, CallbackInfoReturnable<Boolean> ci) {
        if (worldObj.isRemote && ci.getReturnValueZ()) fish$edit(x, y, z);
    }

    @Unique private void fish$edit(int x, int y, int z) {
        if (y < 0 || y >= 256) return;
        int mask = 1 << (y >> 4);
        RayTracingSession.changed(worldObj, xPosition, zPosition, mask, true);
        if (!RayTracingSession.DETAILED) return;
        if (x == 0 || x == 15) RayTracingSession.changed(worldObj, xPosition + (x == 0 ? -1 : 1), zPosition, mask, true);
        if (z == 0 || z == 15) RayTracingSession.changed(worldObj, xPosition, zPosition + (z == 0 ? -1 : 1), mask, true);
    }
}
