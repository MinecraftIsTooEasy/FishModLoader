package worldprobe.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.RenderGlobal;
import net.minecraft.WorldRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Slice;
import worldprobe.MeshCoverage;
import worldprobe.MeshTrial;

/** Only installed in the separate mesh feasibility run. Never consumes a queued build. */
@Mixin(RenderGlobal.class)
public class MeshProbe {
    @WrapOperation(method = "updateRenderers(Lnet/minecraft/EntityLivingBase;Z)Z",
            slice = @Slice(from = @At(value = "CONSTANT", args = "stringValue=rebuild"),
                    to = @At(value = "CONSTANT", args = "stringValue=cleanup")),
            at = @At(value = "INVOKE", target = "Lnet/minecraft/WorldRenderer;updateRenderer()V"),
            require = 1, allow = 1)
    private void measureFar(WorldRenderer section, Operation<Void> original) {
        boolean ready = MeshTrial.selected(section);
        long start = System.nanoTime();
        original.call(section);
        long elapsed = System.nanoTime() - start;
        if (ready) MeshTrial.saved(elapsed);
        MeshCoverage.measure(section, elapsed);
    }
}
