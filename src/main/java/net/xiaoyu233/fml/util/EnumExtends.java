package net.xiaoyu233.fml.util;

import com.chocohead.mm.api.ClassTinkerers;
import com.chocohead.mm.api.EnumAdder;
import net.xiaoyu233.fml.FishLoader;
import net.xiaoyu233.fml.mapping.RuntimeNamespace;

public class EnumExtends {
    public static final EnumAdder CHAT_FORMATTING = ClassTinkerers.enumBuilder(type("EnumChatFormatting"), char.class, int.class, int.class, int.class);
    public static final EnumAdder EQUIPMENT_MATERIAL = ClassTinkerers.enumBuilder(type("EnumEquipmentMaterial"), float.class, int.class, "L" + type("EnumQuality") + ";", String.class);
    public static final EnumAdder PARTICLE = ClassTinkerers.enumBuilder(type("EnumParticle"));
    public static final EnumAdder OPTIONS = ClassTinkerers.enumBuilder(type("EnumOptions"), String.class, boolean.class, boolean.class);

    private static String type(String name) {
        String mcp = "net.minecraft." + name;
        return FishLoader.getRuntimeNamespace() == RuntimeNamespace.NAMED
                ? FishLoader.getMappingResolver().mapClassName("intermediary", mcp) : mcp;
    }

    public static void buildEnumExtending(){
        CHAT_FORMATTING.build();
        EQUIPMENT_MATERIAL.build();
        PARTICLE.build();
        OPTIONS.build();
    }
}
