package org.moddedmite.fishloader.builtin.handshake.game.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.ref.LocalIntRef;
import net.minecraft.Packet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.io.DataInput;

@Mixin(Packet.class)
public class PacketTrans {
    @Inject(method = "readString", at = @At("HEAD"), require = 1)
    private static void injectRemoveStringReadLengthCheck(DataInput par0DataInput, int par1, CallbackInfoReturnable<String> callbackInfo, @Local(argsOnly = true) LocalIntRef maxLength){
        maxLength.set(Integer.MAX_VALUE);
    }
}
