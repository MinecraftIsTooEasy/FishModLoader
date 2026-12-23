package org.moddedmite.fishloader.builtin.handshake.game.mixin;

import com.google.gson.JsonArray;
import net.fabricmc.loader.api.VersionParsingException;
import net.minecraft.Packet2ClientProtocol;
import net.xiaoyu233.fml.network.FMLClientProtocol;
import net.xiaoyu233.fml.reload.utils.LoginPayload;
import net.xiaoyu233.fml.util.RemoteModInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

@Mixin(Packet2ClientProtocol.class)
public abstract class Packet2ClientProtocolTrans implements FMLClientProtocol {
    @Unique private LoginPayload fishloader$login;

    @Override
    public List<RemoteModInfo> getModInfos() throws VersionParsingException {
        return RemoteModInfo.readFromJson(fishloader$login.mods());
    }

    @Override
    public List<String> getSignatures() {
        return fishloader$login.signatures();
    }

    @Inject(method = "<init>(ILjava/lang/String;Ljava/lang/String;I)V", at = @At("RETURN"))
    private void initOutbound(CallbackInfo ci) {
        fishloader$login = LoginPayload.local();
    }

    @Inject(method = "<init>()V", at = @At("RETURN"))
    private void initInbound(CallbackInfo ci) {
        fishloader$login = new LoginPayload(new JsonArray(), new ArrayList<>());
    }

    @Inject(method = "readPacketData", at = @At("RETURN"))
    private void readLogin(DataInput input, CallbackInfo ci) throws IOException {
        fishloader$login = LoginPayload.read(input);
    }

    @Inject(method = "writePacketData", at = @At("RETURN"))
    private void writeLogin(DataOutput output, CallbackInfo ci) throws IOException {
        fishloader$login.write(output);
    }
}
