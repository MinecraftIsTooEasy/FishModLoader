package net.xiaoyu233.fml.reload.event;

import net.minecraft.Entity;

public class EntityRegisterEvent {
    private final EntityRegisterer registerer;
    private final EntityRegistererWithEgg registererWithEgg;

    public EntityRegisterEvent(EntityRegisterer registerer, EntityRegistererWithEgg registererWithEgg) {
        this.registerer = registerer;
        this.registererWithEgg = registererWithEgg;
    }

    public void register(Class<? extends Entity> entityClass, String namespace, String name, int id) {
        this.registerer.register(entityClass, namespace, name, id);
    }

    public void register(Class<? extends Entity> entityClass, String namespace, String name, int id, int eggColorA, int eggColorB){
        this.registererWithEgg.registerWithEgg(entityClass, namespace, name, id, eggColorA, eggColorB);
    }

    public void register(Class<? extends Entity> type, String name, int id) {
        registerer.register(type, name, id);
    }

    public void register(Class<? extends Entity> type, String name, int id, int primary, int secondary) {
        registererWithEgg.registerWithEgg(type, name, id, primary, secondary);
    }

    public interface EntityRegisterer {
        default void register(Class<? extends Entity> type, String name, int id) {
            register(type, "Minecraft", name, id);
        }

        void register(Class<? extends Entity> entityClass,String namespace, String name, int id);
    }

    public interface EntityRegistererWithEgg {
        default void registerWithEgg(Class<? extends Entity> type, String name, int id, int primary, int secondary) {
            registerWithEgg(type, "Minecraft", name, id, primary, secondary);
        }

        void registerWithEgg(Class<? extends Entity> entityClass, String namespace, String name, int id, int eggColorA, int eggColorB);
    }
}
