package org.moddedmite.fishloader.builtin.legacy.game.mixin.registry;

import net.minecraft.CommandHandler;
import net.minecraft.ServerCommandManager;
import net.xiaoyu233.fml.reload.event.CommandRegisterEvent;
import net.xiaoyu233.fml.reload.event.RegistrationDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerCommandManager.class)
public abstract class ServerCommandManagerMixin extends CommandHandler {
    @Inject(method = "<init>", at = @At("RETURN"))
    private void injectRegisterCommand(CallbackInfo callbackInfo){
        RegistrationDispatcher.post(new CommandRegisterEvent(this::registerCommand));
    }
}
