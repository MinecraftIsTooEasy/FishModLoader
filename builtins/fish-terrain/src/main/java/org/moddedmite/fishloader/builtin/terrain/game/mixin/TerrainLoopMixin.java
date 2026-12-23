package org.moddedmite.fishloader.builtin.terrain.game.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.EntityLivingBase;
import net.minecraft.EntityRenderer;
import net.minecraft.Minecraft;
import net.minecraft.RenderGlobal;
import org.moddedmite.fishloader.config.VideoSettings;
import net.xiaoyu233.fml.terrain.TerrainBudget;
import org.lwjglx.opengl.Display;
import org.lwjglx.graphics.FrameMetrics;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** Limit only the caller's retry loop. RenderGlobal retains ownership of its queue. */
@Mixin(EntityRenderer.class)
public abstract class TerrainLoopMixin {
    @Unique private TerrainBudget fish$budget;
    @Unique private boolean fish$updating;

    @WrapOperation(method = "renderWorld(FJ)V", expect = 1, allow = 1, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/RenderGlobal;updateRenderers(Lnet/minecraft/EntityLivingBase;Z)Z"))
    private boolean fish$updateTerrain(RenderGlobal global, EntityLivingBase view, boolean all, Operation<Boolean> original) {
        if (fish$updating || !Display.isVulkan()) return original.call(global, view, all);
        if (fish$budget == null) fish$budget = new TerrainBudget();
        var mc = Minecraft.getMinecraft();
        boolean forced = all || mc.force_rendering_for_screenshot || mc.take_screenshot_next_tick;
        long start = System.nanoTime();
        fish$budget.begin(Display.renderFrame(), start, Display.pacingNanos(), VideoSettings.FPS_LIMIT.get(), forced);
        fish$updating = true;
        try {
            boolean done = original.call(global, view, all);
            boolean stop = fish$budget.finish(done, System.nanoTime() - start);
            if (FrameMetrics.ENABLED) {
                FrameMetrics.terrainCalls++;
                if (!done && stop) FrameMetrics.terrainYields++;
            }
            return stop;
        } finally {
            fish$updating = false;
        }
    }
}
