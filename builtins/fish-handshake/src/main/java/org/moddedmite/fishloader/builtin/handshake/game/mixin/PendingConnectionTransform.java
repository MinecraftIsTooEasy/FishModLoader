package org.moddedmite.fishloader.builtin.handshake.game.mixin;

import net.minecraft.NetLoginHandler;
import net.minecraft.Packet2ClientProtocol;
import net.xiaoyu233.fml.network.FMLClientProtocol;
import net.xiaoyu233.fml.network.LoginModCheck;
import org.moddedmite.fishloader.builtin.handshake.HandshakeSettings;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(NetLoginHandler.class)
public abstract class PendingConnectionTransform {
    @Shadow public abstract void raiseErrorAndDisconnect(String reason);

    @Inject(method = "handleClientProtocol", at = @At("HEAD"), cancellable = true)
    private void checkClientMods(Packet2ClientProtocol packet, CallbackInfo ci) {
        var reason = LoginModCheck.check((FMLClientProtocol) packet, HandshakeSettings.allowClientMods());
        if (reason.isPresent()) {
            raiseErrorAndDisconnect(reason.get());
            ci.cancel();
        }
    }
}
