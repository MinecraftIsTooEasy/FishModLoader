package org.moddedmite.fishloader.builtin.legacy.game.mixin.client;

import net.minecraft.TileEntity;
import net.minecraft.TileEntityRenderer;
import net.minecraft.TileEntitySpecialRenderer;
import net.xiaoyu233.fml.reload.event.RegistrationDispatcher;
import net.xiaoyu233.fml.reload.event.TileEntityRendererRegisterEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.Collection;
import java.util.Map;

@Mixin(TileEntityRenderer.class)
public class TileEntityRendererMixin {
    @Redirect(method = "<init>", at = @At(value = "INVOKE", target = "Ljava/util/Map;values()Ljava/util/Collection;"))
    private Collection<TileEntitySpecialRenderer> injectRegisterRenderer(Map<Class<? extends TileEntity>, TileEntitySpecialRenderer> rendererMap){
        RegistrationDispatcher.post(new TileEntityRendererRegisterEvent(rendererMap::put));
        return rendererMap.values();
    }
}
