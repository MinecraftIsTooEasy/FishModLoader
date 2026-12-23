package org.moddedmite.fishloader.builtin.fixes.game.mixin;

import net.minecraft.WorldServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;

@Mixin(WorldServer.class)
public class FixServerCrash {
   @Overwrite
   public void verifyWMs() {
   }
}
