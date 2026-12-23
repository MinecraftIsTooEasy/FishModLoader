package org.moddedmite.fishloader.builtin.legacy.game.mixin;

import net.minecraft.*;
import net.minecraft.server.MinecraftServer;
import net.xiaoyu233.fml.FishLoader;
import net.xiaoyu233.fml.reload.event.HandleChatCommandEvent;
import net.xiaoyu233.fml.reload.event.MITEEvents;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.spongepowered.asm.mixin.injection.callback.LocalCapture;

@Mixin(CommandHandler.class)
public class CommandHandlerTrans {

    @Inject(method = "executeCommand", locals = LocalCapture.CAPTURE_FAILHARD, cancellable = true,
            at = @At(value = "INVOKE_ASSIGN", shift = At.Shift.AFTER,
                    target = "Lnet/minecraft/EnumCommand;get(Ljava/lang/String;)Lnet/minecraft/EnumCommand;"))
    private void onCommandExecuted(ICommandSender sender, String text, boolean permissionOverride,
                                   CallbackInfoReturnable<Integer> callback, MinecraftServer server,
                                   WorldServer world, ServerPlayer player, EnumCommand command) {
        HandleChatCommandEvent event = new HandleChatCommandEvent(sender, text, player, world);
        MITEEvents.MITE_EVENT_BUS.post(event);
        if (event.isExecuteSuccess()) {
            callback.setReturnValue(1);
            return;
        }
        if (!text.startsWith("configs reload")) return;

        if (player != null && server.isDedicatedServer()) {
            player.sendChatToPlayer(ChatMessageComponent.createFromText("你不是服务器控制台,无法重载配置")
                    .setColor(EnumChatFormatting.RED));
            callback.setReturnValue(-1);
        } else if (player != null && server instanceof IntegratedServer
                && !Minecraft.getClientPlayer().getEntityName().equals(player.getEntityName())) {
            player.sendChatToPlayer(ChatMessageComponent.createFromText("你不是局域网主机,无法重载配置")
                    .setColor(EnumChatFormatting.RED));
            callback.setReturnValue(-1);
        } else {
            server.sendChatToPlayer(ChatMessageComponent.createFromText("[Server] 正在重载所有配置文件"));
            FishLoader.reloadAllConfigs();
            callback.setReturnValue(1);
        }
    }
}
