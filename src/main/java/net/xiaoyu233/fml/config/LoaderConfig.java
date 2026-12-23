package net.xiaoyu233.fml.config;

import net.xiaoyu233.fml.classloading.dump.DumpStage;
import org.moddedmite.fishloader.builtin.BuiltinSettings;
import org.moddedmite.fishloader.config.VideoSettings;

import java.io.File;

/** Built-in settings. Disk keys and the legacy Java fields share the same values. */
public final class LoaderConfig {
    private LoaderConfig() {}

    private static final BuiltinSettings SETTINGS = BuiltinSettings.instance();
    public static final ModConfig INSTANCE = SETTINGS.config;
    public static final ConfigValue<Boolean> TNT_FIX = SETTINGS.tntFix;
    public static final ConfigValue<Boolean> ALLOW_CLIENT_MODS = SETTINGS.allowClientMods;
    // Video settings are edited in-game. Keep the Java handle shared with legacy mods.
    static final ModConfig VIDEO = VideoSettings.VIDEO;
    public static final ConfigValue<Integer> FPS_LIMIT = VideoSettings.FPS_LIMIT;
    public static final ConfigValue<Boolean> DEBUG = SETTINGS.debug;
    public static final ConfigValue<Boolean> PROFILE_STARTUP = SETTINGS.profileStartup;
    public static final ConfigValue<Boolean> DEV_ENV = SETTINGS.devEnv;
    public static final ConfigValue<Boolean> PRINT_ENTITY_DAMAGE_INFO = SETTINGS.printEntityDamageInfo;
    public static final ConfigValue<Boolean> PRINT_CLASSLOAD_INFO = SETTINGS.printClassloadInfo;
    public static final ConfigValue<File> DUMP_PATH = SETTINGS.dumpPath;
    public static final ConfigValue<String> DUMP_PREFIX = SETTINGS.dumpPrefix;
    public static final ConfigValue<Boolean> DUMP_CLASS = SETTINGS.dumpClass;

    static {
        INSTANCE.registry().getRoot().withComment("FishLoader配置文件");
        INSTANCE.category("Fix").withComment("修复");
        INSTANCE.category("Server").withComment("服务端");
        INSTANCE.category("Debug").withComment("调试");
        INSTANCE.category("Debug.DumpClass").withComment("类导出").addEntry(DumpStage.makeExportCategory());
    }

    @Deprecated(since = "4.0.0")
    public static ConfigRegistry legacyRegistry() { return INSTANCE.registry(); }
}
