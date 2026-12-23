package net.xiaoyu233.fml.config;

import net.xiaoyu233.fml.classloading.dump.DumpStage;
import net.xiaoyu233.fml.util.Constants;

import java.io.File;

/** Built-in settings. Disk keys and the legacy Java fields share the same values. */
public final class LoaderConfig {
    private LoaderConfig() {}

    public static final ModConfig INSTANCE = ModConfig.create("fishmodloader.json", Constants.FML_CONFIG_VERSION);
    public static final ConfigValue<Boolean> TNT_FIX = INSTANCE.define("Fix.TNTFix", true, ValueCodec.BOOLEAN)
            .comment("修复TNT刷物品漏洞");
    public static final ConfigValue<Boolean> ALLOW_CLIENT_MODS = INSTANCE.define("Server.allowClientMods", true, ValueCodec.BOOLEAN)
            .comment("允许客户端使用客户端模组(如坐标器)");
    // Video settings are edited in-game. Keep the Java handle shared with legacy mods.
    static final ModConfig VIDEO = ModConfig.create("fish-video.json", 1);
    public static final ConfigValue<Integer> FPS_LIMIT = VIDEO.define("fpsLimit", 120, ValueCodec.INT);
    public static final ConfigValue<Boolean> DEBUG = INSTANCE.define("Debug.debug", false, ValueCodec.BOOLEAN)
            .comment("开启调试模式");
    public static final ConfigValue<Boolean> PROFILE_STARTUP = INSTANCE.define("Debug.profileStartup", false, ValueCodec.BOOLEAN)
            .comment("记录启动阶段和模组入口耗时").requiresRestart();
    public static final ConfigValue<Boolean> DEV_ENV = INSTANCE.define("Debug.dev_env", true, ValueCodec.BOOLEAN)
            .comment("开发环境下自动开启MITE的DEV模式");
    public static final ConfigValue<Boolean> PRINT_ENTITY_DAMAGE_INFO = INSTANCE.define("Debug.print_entity_damage_info", true, ValueCodec.BOOLEAN)
            .comment("输出实体受到伤害信息");
    public static final ConfigValue<Boolean> PRINT_CLASSLOAD_INFO = INSTANCE.define("Debug.printClassloadInfo", false, ValueCodec.BOOLEAN)
            .comment("输出类加载信息");
    public static final ConfigValue<File> DUMP_PATH = INSTANCE.define("Debug.DumpClass.dumpPath", new File(".", ".mixin.out"), ValueCodec.FILE)
            .comment("类文件输出目录");
    public static final ConfigValue<String> DUMP_PREFIX = INSTANCE.define("Debug.DumpClass.dumpPrefix", "net.minecraft", ValueCodec.STRING)
            .comment("导出类文件包名所需前缀");
    public static final ConfigValue<Boolean> DUMP_CLASS = INSTANCE.define("Debug.DumpClass.dumpClass", false, ValueCodec.BOOLEAN)
            .comment("输出Mixin处理后的类文件");

    static {
        INSTANCE.registry().getRoot().withComment("FishLoader配置文件");
        INSTANCE.category("Fix").withComment("修复");
        INSTANCE.category("Server").withComment("服务端");
        INSTANCE.category("Debug").withComment("调试");
        INSTANCE.category("Debug.DumpClass").withComment("类导出").addEntry(DumpStage.makeExportCategory());
    }

    /** Older clients still use the original configuration editor and storage location. */
    public static void useLegacyFrameLimit() {
        INSTANCE.category("Client").withComment("客户端").addEntry(FPS_LIMIT.entry.withComment("FPS最大值"));
    }

    @Deprecated(since = "4.0.0")
    public static ConfigRegistry legacyRegistry() { return INSTANCE.registry(); }
}
