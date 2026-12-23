package org.moddedmite.fishloader.builtin.raytracing.game.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.EntityLivingBase;
import net.minecraft.EntityRenderer;
import net.minecraft.RenderGlobal;
import org.lwjglx.opengl.Display;
import org.moddedmite.fishloader.builtin.raytracing.game.RayTracingSession;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(EntityRenderer.class)
public abstract class EntityRendererMixin {
    // One opaque pass and two alternative translucent paths in R196.
    @WrapOperation(method = "renderWorld(FJ)V", expect = 3, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/RenderGlobal;sortAndRender(Lnet/minecraft/EntityLivingBase;ID)I"))
    private int fish$lightTerrain(RenderGlobal global, EntityLivingBase view, int pass, double partialTick,
                                  Operation<Integer> original) {
        if (pass == 1 && RayTracingSession.WATER && Display.isVulkan()) {
            try (var scope = Display.beginTerrainLighting()) {
                if (scope != null) scope.water();
                return original.call(global, view, pass, partialTick);
            }
        }
        if (pass != 0 || !Display.isVulkan() || view.worldObj == null || !view.worldObj.isRemote)
            return original.call(global, view, pass, partialTick);
        if (RayTracingSession.SHADOWS && !RayTracingSession.supportsLighting(view.worldObj))
            return original.call(global, view, pass, partialTick);
        var sun = RayTracingSession.SHADOWS ? RayTracingSession.sunlight(view.worldObj, (float) partialTick) : null;
        if (RayTracingSession.SHADOWS && sun == null && !RayTracingSession.DETAILED)
            return original.call(global, view, pass, partialTick);
        try (var scope = Display.beginTerrainLighting()) {
            if (scope != null) RayTracingSession.prepare(scope, view, partialTick, sun);
            return original.call(global, view, pass, partialTick);
        }
    }

    // Fancy graphics replays the translucent lists after a color-masked depth pass.
    @WrapOperation(method = "renderWorld(FJ)V", expect = 1, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/RenderGlobal;renderAllRenderLists(ID)V"))
    private void fish$reflectWater(RenderGlobal global, int pass, double partialTick, Operation<Void> original) {
        if (pass == 1 && RayTracingSession.WATER && Display.isVulkan()) {
            try (var scope = Display.beginTerrainLighting()) {
                if (scope != null) scope.water();
                original.call(global, pass, partialTick);
            }
        } else original.call(global, pass, partialTick);
    }
}
