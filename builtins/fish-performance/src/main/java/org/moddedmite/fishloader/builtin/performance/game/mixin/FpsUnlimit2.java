package org.moddedmite.fishloader.builtin.performance.game.mixin;

import net.minecraft.EntityRenderer;
import org.moddedmite.fishloader.config.VideoSettings;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;

@Mixin(value = EntityRenderer.class, priority = 999)
public class FpsUnlimit2 {
    @Overwrite
    public static int performanceToFps(int ignoredMode) {
        // The main loop skips Display.sync when uncapped. MITE still divides by this
        // value for terrain work in Balanced and Power saver, so keep that deadline finite.
        int fps = VideoSettings.FPS_LIMIT.get();
        return fps > 0 ? fps : VideoSettings.FPS_LIMIT.defaultValue();
    }
}
