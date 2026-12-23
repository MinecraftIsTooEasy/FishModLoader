package org.moddedmite.fishloader.builtin.resource.game.mixin;

import net.minecraft.Locale;
import net.minecraft.ResourceManager;
import net.minecraft.StatCollector;
import net.xiaoyu233.fml.reload.utils.LanguageLoader;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.Map;

@Mixin(Locale.class)
public abstract class LanguageLoaderTrans {
    @Shadow Map<String, String> field_135032_a;
    @Shadow private void checkUnicode() { throw new AssertionError(); }

    @Inject(method = "loadLocaleDataFiles", at = @At("HEAD"), cancellable = true)
    private void loadLanguages(ResourceManager manager, List<String> languages, CallbackInfo ci) {
        LanguageLoader.load(manager, languages, field_135032_a);
        checkUnicode();
        ci.cancel();
    }

    @Inject(method = "translateKeyPrivate", at = @At(value = "HEAD"), cancellable = true)
    private void betterTranslation(String registerName, CallbackInfoReturnable<String> cir) {
        String localeTranslation = this.field_135032_a.get(registerName);
        if (localeTranslation != null) {
            cir.setReturnValue(localeTranslation);
        } else {
            String statTranslation = StatCollector.translateToLocal(registerName);
            cir.setReturnValue((statTranslation != null ? statTranslation : registerName));
        }
    }
}
