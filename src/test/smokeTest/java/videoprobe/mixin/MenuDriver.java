package videoprobe.mixin;

import net.minecraft.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import videoprobe.VideoProbe;

@Mixin(Minecraft.class)
public class MenuDriver {
    @Redirect(method = "runGameLoop", at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/Display;sync(I)V"))
    private void recordFrameLimit(int fps) {
        VideoProbe.recordSync(fps);
        org.lwjglx.opengl.Display.sync(fps);
    }

    @Inject(method = "runGameLoop", at = @At("RETURN"))
    private void probeVideoScreen(CallbackInfo ci) throws Exception {
        VideoProbe.frame((Minecraft)(Object)this);
    }
}
