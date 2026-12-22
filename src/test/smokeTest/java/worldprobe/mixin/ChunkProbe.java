package worldprobe.mixin;

import net.minecraft.EntityLivingBase;
import net.minecraft.RenderGlobal;
import net.minecraft.WorldRenderer;
import org.lwjglx.graphics.FrameMetrics;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import worldprobe.WorldProfile;

import java.util.List;

/** One camera pass can call updateRenderers repeatedly. Sample the game's own counter
 * around each call because Minecraft periodically resets it outside the render pass. */
@Mixin(RenderGlobal.class)
public class ChunkProbe {
    @Shadow private List<?> worldRenderersToUpdate;
    private int probeUpdated;
    private long probeStart;

    @Inject(method = "updateRenderers", at = @At("HEAD"))
    private void beforeChunks(EntityLivingBase viewer, boolean all, CallbackInfoReturnable<Boolean> ci) {
        if (!FrameMetrics.DETAIL) return;
        probeUpdated = WorldRenderer.chunksUpdated;
        probeStart = System.nanoTime();
    }

    @Inject(method = "updateRenderers", at = @At("RETURN"))
    private void afterChunks(EntityLivingBase viewer, boolean all, CallbackInfoReturnable<Boolean> ci) {
        if (!FrameMetrics.DETAIL) return;
        WorldProfile.chunkNanos += System.nanoTime() - probeStart;
        WorldProfile.chunkCalls++;
        WorldProfile.updated += WorldRenderer.chunksUpdated - probeUpdated;
        WorldProfile.backlog = worldRenderersToUpdate.size();
    }
}
