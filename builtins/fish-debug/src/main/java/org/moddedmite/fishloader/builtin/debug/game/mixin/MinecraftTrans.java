package org.moddedmite.fishloader.builtin.debug.game.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.Minecraft;
import net.xiaoyu233.fml.FishLoader;
import net.xiaoyu233.fml.config.LoaderConfig;
import org.moddedmite.fishloader.builtin.debug.DebugSettings;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Minecraft.class)
public class MinecraftTrans {
    @Shadow
    private static String error_message;

    @Overwrite
    public static void setErrorMessage(String text, boolean echo_to_err) {
        FishLoader.LOGGER.error(text);
        if (LoaderConfig.DEBUG.get()){
            if (echo_to_err && (error_message == null || !error_message.equals(text))) {
                System.err.println(text);
            }
            if (error_message == null) {
                error_message = text.replaceAll("\n", "");
            }
        }
    }

    @ModifyReturnValue(method = "inDevMode", at = @At("TAIL"))
    private static boolean inDevMode(boolean original) {
        if (FishLoader.isDevelopmentEnvironment() && DebugSettings.devEnv())
            return true;
        return original;
    }
}
