package org.moddedmite.fishloader.builtin.legacy.game.mixin.registry;

import com.google.common.collect.ImmutableMap;
import net.minecraft.Entity;
import net.minecraft.EntityList;
import net.xiaoyu233.fml.FishLoader;
import net.xiaoyu233.fml.reload.event.EntityRegisterEvent;
import net.xiaoyu233.fml.reload.event.RegistrationDispatcher;
import net.xiaoyu233.fml.reload.utils.EntityUtil;
import net.xiaoyu233.fml.util.WriteLockField;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.HashMap;
import java.util.Map;

@Mixin(EntityList.class)
public class EntityRegistryMixin {
    @Shadow
    private static void addMapping(Class par0Class, String par1Str, int par2) {}

    @Shadow
    private static void addMapping(Class par0Class, String par1Str, int par2, int par3, int par4) {}

    @Inject(method = "<clinit>",at = @At("RETURN"))
    private static void injectClinit(CallbackInfo ci){
        Map<Class<? extends Entity>, WriteLockField<String>> namespaces = new HashMap<>();
        RegistrationDispatcher.post(new EntityRegisterEvent((type, namespace, name, id) -> {
            fishloader$recordEntity(namespaces, type, namespace, id);
            addMapping(type, name, id);
        }, (type, namespace, name, id, primary, secondary) -> {
            fishloader$recordEntity(namespaces, type, namespace, id);
            addMapping(type, name, id, primary, secondary);
        }));
        EntityUtil.initEntityNamespaceMap(ImmutableMap.copyOf(namespaces));
    }

    @Unique
    private static void fishloader$recordEntity(Map<Class<? extends Entity>, WriteLockField<String>> namespaces,
                                                Class<? extends Entity> type, String namespace, int id) {
        var previous = namespaces.putIfAbsent(type, WriteLockField.createLocked(namespace));
        if (previous != null) {
            throw new IllegalArgumentException("Duplicate entity " + type.getName() + " in namespaces "
                    + previous.get() + " and " + namespace + " (ID " + id + ")");
        }
        Class<?> existing = EntityList.getClassFromID(id);
        if (existing != null && existing != type) {
            // Vanilla allows replacing an existing mapping.
            FishLoader.LOGGER.warn("Entity ID {} remapped from {} to {}", id, existing.getName(), type.getName());
        }
    }
}
