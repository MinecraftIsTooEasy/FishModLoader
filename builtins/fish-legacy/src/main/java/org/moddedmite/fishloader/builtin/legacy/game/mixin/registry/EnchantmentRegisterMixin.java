package org.moddedmite.fishloader.builtin.legacy.game.mixin.registry;

import net.minecraft.Enchantment;
import net.xiaoyu233.fml.reload.event.EnchantmentRegistryEvent;
import net.xiaoyu233.fml.reload.event.RegistrationDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Arrays;
import java.util.Objects;

@Mixin(Enchantment.class)
public class EnchantmentRegisterMixin {
    @Mutable
    @Accessor("enchantmentsBookList")
    private static void fishloader$setEnchantmentsBookList(Enchantment[] enchantments) {
        throw new AssertionError();
    }

    @Inject(method = "<clinit>", at = @At("RETURN"))
    private static void injectRegister(CallbackInfo callbackInfo) {
        EnchantmentRegistryEvent event = new EnchantmentRegistryEvent();
        RegistrationDispatcher.post(event);
        if (!event.getEnchantmentList().isEmpty()) {
            fishloader$setEnchantmentsBookList(Arrays.stream(Enchantment.enchantmentsList)
                    .filter(Objects::nonNull).toArray(Enchantment[]::new));
        }
    }
}
