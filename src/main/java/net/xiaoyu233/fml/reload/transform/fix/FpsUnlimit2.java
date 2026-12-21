package net.xiaoyu233.fml.reload.transform.fix;

import net.minecraft.EntityRenderer;
import net.xiaoyu233.fml.config.LoaderConfig;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;

@Mixin(value = EntityRenderer.class, priority = 999)
public class FpsUnlimit2 {
    @Overwrite
    public static int performanceToFps(int par0) {
        return LoaderConfig.FPS_LIMIT.get();
    }
}
