package net.xiaoyu233.fml.util;

import org.moddedmite.fishloader.mapping.MappedGame;

public class Constants {
    // Keep existing mod dependencies and login packets compatible across the rename.
    public static final String LOGIN_SIGNATURE = "FishModLoader";
    public static final String MOD_ID = "fishloader";
    public static final String LEGACY_MOD_ID = "fishmodloader";
    public static final String LOADER_MIXINS = "fishloader.mixins.json";
    public static final String VERSION = BuildVersion.VERSION;
    public static final String CACHE_DIR = MappedGame.CACHE_DIR;
    public static final int FML_SAVE_VERSION = 1;
    public static final int FML_CONFIG_VERSION = 1;
}
