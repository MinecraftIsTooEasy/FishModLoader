package org.moddedmite.fishloader.builtin.mite.game.mixin;

import net.minecraft.server.MinecraftServer;
import net.xiaoyu233.fml.relaunch.ModEntrypoints;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MinecraftServer.class)
public class ServerEntrypointMixin {
    @Inject(method = "main", at = @At(value = "INVOKE", target = "Lnet/minecraft/StatList;nopInit()V", shift = At.Shift.BEFORE), require = 1)
    private static void injectMain(CallbackInfo callbackInfo) {
        ModEntrypoints.initializeServer();
    }
}
