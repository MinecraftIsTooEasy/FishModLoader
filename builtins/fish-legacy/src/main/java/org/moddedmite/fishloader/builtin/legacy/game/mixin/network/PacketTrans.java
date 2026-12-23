package org.moddedmite.fishloader.builtin.legacy.game.mixin.network;

import net.minecraft.Packet;
import net.xiaoyu233.fml.reload.event.PacketRegisterEvent;
import net.xiaoyu233.fml.reload.event.RegistrationDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;


@Mixin(Packet.class)
public class PacketTrans {
    @Shadow
    static void addIdClassMapping(int par0, boolean par1, boolean par2, Class par3Class){}
    @Inject(method = "<clinit>", at = @At("RETURN"))
    private static void injectRegisterPacket(CallbackInfo callback){
        RegistrationDispatcher.post(new PacketRegisterEvent((id, client, server, type) -> {
            try {
                addIdClassMapping(id, client, server, type);
            } catch (IllegalArgumentException conflict) {
                throw new IllegalArgumentException("Cannot register packet " + type.getName() + " with ID " + id, conflict);
            }
        }));
    }
}
