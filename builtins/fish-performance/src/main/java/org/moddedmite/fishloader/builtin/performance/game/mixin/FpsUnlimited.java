package org.moddedmite.fishloader.builtin.performance.game.mixin;

import net.minecraft.Minecraft;
import org.moddedmite.fishloader.config.VideoSettings;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;

@Mixin(value = Minecraft.class, priority = 999)
public class FpsUnlimited {
   @Overwrite
   private int getLimitFramerate() {
      return VideoSettings.FPS_LIMIT.get();
   }
}
