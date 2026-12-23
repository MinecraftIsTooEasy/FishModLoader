package org.moddedmite.fishloader.builtin.fixes.game.mixin;

import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MinecraftServer.class)
public class MinecraftServerTrans {
   @Shadow
   private static boolean treachery_detected;
   @Shadow
   private static int treachery_shutdown_counter;

   @Inject(method = "setTreacheryDetected", at = @At("HEAD"), cancellable = true)
   private static void removeTreacheryDetect(CallbackInfo info) {
      treachery_detected = false;
      treachery_shutdown_counter = 0;
      info.cancel();
   }
}
