package org.moddedmite.fishloader.builtin.fixes.game.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.ReferenceFileWriter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ReferenceFileWriter.class)
public abstract class ItemReachTranslationFix {
    @WrapOperation(method = "writeItemReachFile", require = 1,
            at = @At(value = "INVOKE", target = "Ljava/lang/String;substring(I)Ljava/lang/String;"))
    private static String stripEnglishMaterialPrefix(String name, int start, Operation<String> original) {
        // MITE 196 assumes every translation starts with "Iron " or "Wooden ".
        if (start == "Iron ".length() && name.startsWith("Iron ")
                || start == "Wooden ".length() && name.startsWith("Wooden ")) {
            return original.call(name, start);
        }
        return name;
    }
}
