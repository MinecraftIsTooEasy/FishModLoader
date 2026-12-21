package net.xiaoyu233.fml.reload.transform.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.DefaultResourcePack;
import net.minecraft.ResourceLocation;
import net.xiaoyu233.fml.ModResourceManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.io.InputStream;
import java.util.Set;

@Mixin(DefaultResourcePack.class)
public abstract class DefaultResourcePackMixin {
    @WrapOperation(
            method = "getInputStream",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/DefaultResourcePack;getResourceStream(Lnet/minecraft/ResourceLocation;)Ljava/io/InputStream;"
            )
    )
    private InputStream wrapFixLanguageLoad(DefaultResourcePack instance, ResourceLocation resourceLocation, Operation<InputStream> original) {
        String resourceDomain = resourceLocation.getResourceDomain();
        String resourcePath = resourceLocation.getResourcePath();
        if (resourcePath.contains(".lang") && (resourceDomain.equals("minecraft") || resourceDomain.equals("legacy") ||
                resourceDomain.equals("objects") || resourceDomain.equals("virtual") || resourceDomain.equals("indexes"))) {
            if (!resourcePath.contains("en_US")) {
                return null;
            }
        }// deal with vanilla lang reading, it works though idk why
        return original.call(instance, resourceLocation);
    }

    @Inject(method = "<clinit>", at = @At("RETURN"))
    private static void addDefaultResourceDomain(CallbackInfo ci) {
        ModResourceManager.getNamespaces().add("minecraft");
        ModResourceManager.getNamespaces().add("fishmodloader");
    }

    @Overwrite
    private InputStream getResourceStream(ResourceLocation resourceLocation) {
        return DefaultResourcePack.class.getResourceAsStream("/assets/" + resourceLocation.getResourceDomain() + "/" + resourceLocation.getResourcePath());
    }

    @Overwrite
    public Set<?> getResourceDomains() {
        return ModResourceManager.getNamespaces();
    }
}
