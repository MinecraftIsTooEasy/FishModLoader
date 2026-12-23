package org.moddedmite.fishloader.builtin.mite.game.mixin;

import net.minecraft.client.main.Main;
import net.xiaoyu233.fml.relaunch.ModEntrypoints;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Main.class)
public class ClientEntrypointMixin {
    @Inject(method = "main", at = @At(value = "NEW", target = "(Lnet/minecraft/Session;IIZZLjava/io/File;Ljava/io/File;Ljava/io/File;Ljava/net/Proxy;Ljava/lang/String;)Lnet/minecraft/Minecraft;", shift = At.Shift.BEFORE))
    private static void injectMain(CallbackInfo callbackInfo) {
        ModEntrypoints.initializeClient();
    }
}
