package org.moddedmite.fishloader.builtin.legacy.game.mixin.registry;

import net.minecraft.TileEntity;
import net.xiaoyu233.fml.reload.event.RegistrationDispatcher;
import net.xiaoyu233.fml.reload.event.TileEntityRegisterEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(TileEntity.class)
public abstract class TileEntityRegistryMixin {
    @Shadow
    protected static void addMapping(Class<?> par0Class, String par1Str) {

    }

    @Inject(method = "<clinit>", at = @At("RETURN"))
    private static void injectRegister(CallbackInfo callbackInfo){
        RegistrationDispatcher.post(new TileEntityRegisterEvent(TileEntityRegistryMixin::addMapping));
    }
}
