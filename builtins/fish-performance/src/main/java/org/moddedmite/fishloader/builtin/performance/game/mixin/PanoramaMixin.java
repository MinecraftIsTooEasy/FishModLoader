package org.moddedmite.fishloader.builtin.performance.game.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.DynamicTexture;
import net.minecraft.ResourceLocation;
import net.minecraft.TextureManager;
import net.minecraft.GuiMainMenu;
import net.minecraft.GuiScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(GuiMainMenu.class)
public abstract class PanoramaMixin extends GuiScreen {
    // Each initGui would otherwise register another permanent 256x256 background in TextureManager.
    @Unique private static ResourceLocation fish$panorama;

    @WrapOperation(method = "initGui", at = @At(value = "NEW", target = "(II)Lnet/minecraft/DynamicTexture;"))
    private DynamicTexture fish$reusePanorama(int width, int height, Operation<DynamicTexture> original) {
        if (width == 256 && height == 256 && fish$panorama != null
                && mc.getTextureManager().getTexture(fish$panorama) instanceof DynamicTexture texture) return texture;
        return original.call(width, height);
    }

    @WrapOperation(method = "initGui", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/TextureManager;getDynamicTextureLocation(Ljava/lang/String;Lnet/minecraft/DynamicTexture;)Lnet/minecraft/ResourceLocation;"))
    private ResourceLocation fish$registerPanorama(TextureManager manager, String name, DynamicTexture texture,
                                                   Operation<ResourceLocation> original) {
        if (!"background".equals(name)) return original.call(manager, name, texture);
        if (fish$panorama == null || manager.getTexture(fish$panorama) != texture)
            fish$panorama = original.call(manager, name, texture);
        return fish$panorama;
    }
}
