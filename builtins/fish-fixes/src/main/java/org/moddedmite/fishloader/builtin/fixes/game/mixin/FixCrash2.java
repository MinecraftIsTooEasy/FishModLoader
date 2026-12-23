package org.moddedmite.fishloader.builtin.fixes.game.mixin;

import net.minecraft.TexturedQuad;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;

@Mixin(TexturedQuad.class)
public class FixCrash2 {
   @Overwrite
   private static void SysX() {
   }

   @Overwrite
   private static boolean isRbf() {
      return true;
   }

   @Overwrite
   private static void method2() {
   }
}
