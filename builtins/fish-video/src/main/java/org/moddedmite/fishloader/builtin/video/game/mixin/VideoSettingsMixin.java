package org.moddedmite.fishloader.builtin.video.game.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.GuiOptions;
import net.minecraft.GuiVideoSettings;
import net.minecraft.GuiScreen;
import net.xiaoyu233.fml.video.VideoScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Leave direct openings (including the classic page) and other mods' subclasses alone. */
@Mixin(GuiOptions.class)
public abstract class VideoSettingsMixin extends GuiScreen {
    @ModifyExpressionValue(method = "actionPerformed", expect = 1, allow = 1,
            at = @At(value = "NEW", target = "net/minecraft/GuiVideoSettings"))
    private GuiVideoSettings fish$video(GuiVideoSettings original) {
        return original.getClass() == GuiVideoSettings.class
                ? new VideoScreen(this, mc.gameSettings) : original;
    }
}
