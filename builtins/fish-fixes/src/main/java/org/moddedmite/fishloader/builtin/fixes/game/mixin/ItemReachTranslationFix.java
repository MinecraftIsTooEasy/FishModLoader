package org.moddedmite.fishloader.builtin.fixes.game.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.ReferenceFileWriter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

// Glacier overwrites the writer at priority 1000 and removes both substring calls.
// Inspect its replacement too, applying the fix only where a prefix is stripped.
@Mixin(value = ReferenceFileWriter.class, priority = 1001)
public abstract class ItemReachTranslationFix {
    @WrapOperation(method = "writeItemReachFile", require = 0, expect = 0,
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
