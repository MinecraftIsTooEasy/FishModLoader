package org.moddedmite.fishloader.builtin.legacy.game.mixin.registry;

import net.minecraft.GameSettings;
import net.minecraft.ResourceManager;
import net.minecraft.SoundManager;
import net.xiaoyu233.fml.reload.event.RegistrationDispatcher;
import net.xiaoyu233.fml.reload.event.SoundsRegisterEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.io.File;

@Mixin(SoundManager.class)
public abstract class SoundsRegistryMixin {
    @Inject(method = "<init>", at = @At("RETURN"))
    private void onSoundRegistry(ResourceManager par1ResourceManager, GameSettings par2GameSettings, File par3File, CallbackInfo ci) {
        RegistrationDispatcher.post(new SoundsRegisterEvent((SoundManager) (Object) this));
    }
}
