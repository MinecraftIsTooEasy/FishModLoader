package example.mixin;

import net.minecraft.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ResourceLocation.class)
public abstract class ResourceLocationMixin {
    @Shadow public abstract String getResourceDomain();

    @Inject(method = "getResourcePath", at = @At("RETURN"), cancellable = true)
    private void exampleMod$resolveMarker(CallbackInfoReturnable<String> result) {
        if ("example_mod".equals(getResourceDomain()) && "alias.txt".equals(result.getReturnValue())) {
            result.setReturnValue("marker.txt");
        }
    }
}
