package org.moddedmite.fishloader.builtin.debug;

import net.xiaoyu233.fml.config.ConfigValue;
import org.moddedmite.fishloader.builtin.BuiltinSettings;

public final class DebugSettings {
    private static final ConfigValue<Boolean> DEV_ENV = BuiltinSettings.flag("fish-debug", "Debug.dev_env");
    private static final ConfigValue<Boolean> PRINT_ENTITY_DAMAGE_INFO = BuiltinSettings.flag("fish-debug", "Debug.print_entity_damage_info");

    private DebugSettings() {}

    public static boolean devEnv() { return DEV_ENV.get(); }
    public static boolean printEntityDamageInfo() { return PRINT_ENTITY_DAMAGE_INFO.get(); }
}
