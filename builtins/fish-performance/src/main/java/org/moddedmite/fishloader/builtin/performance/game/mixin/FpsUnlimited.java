package org.moddedmite.fishloader.builtin.performance.game.mixin;

import net.minecraft.Minecraft;
import net.xiaoyu233.fml.config.LoaderConfig;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;

@Mixin(value = Minecraft.class, priority = 999)
public class FpsUnlimited {
   @Overwrite
   private int getLimitFramerate() {
      return LoaderConfig.FPS_LIMIT.get();
   }
}
