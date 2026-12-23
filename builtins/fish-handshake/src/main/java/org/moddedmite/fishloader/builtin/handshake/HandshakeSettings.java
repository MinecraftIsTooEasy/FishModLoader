package org.moddedmite.fishloader.builtin.handshake;

import net.xiaoyu233.fml.config.ConfigValue;
import org.moddedmite.fishloader.builtin.BuiltinSettings;

public final class HandshakeSettings {
    private static final ConfigValue<Boolean> ALLOW_CLIENT_MODS = BuiltinSettings.flag("fish-handshake", "Server.allowClientMods");

    private HandshakeSettings() {}

    public static boolean allowClientMods() { return ALLOW_CLIENT_MODS.get(); }
}
