package org.moddedmite.fishloader.builtin.fixes;

import net.xiaoyu233.fml.config.ConfigValue;
import org.moddedmite.fishloader.builtin.BuiltinSettings;

public final class FixSettings {
    private static final ConfigValue<Boolean> TNT = BuiltinSettings.flag("fish-fixes", "Fix.TNTFix");

    private FixSettings() {}

    public static boolean fixTnt() { return TNT.get(); }
}
