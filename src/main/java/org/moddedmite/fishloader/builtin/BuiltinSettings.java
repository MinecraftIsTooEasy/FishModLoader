package org.moddedmite.fishloader.builtin;

import net.xiaoyu233.fml.config.ConfigValue;
import net.xiaoyu233.fml.config.ModConfig;
import net.xiaoyu233.fml.config.ValueCodec;
import net.xiaoyu233.fml.util.Constants;
import org.moddedmite.fishloader.builtin.BuiltinModule.Setting;

import java.io.File;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Map;

/** The parent loader owns every handle, including those of disabled modules. */
public final class BuiltinSettings {
    private static final class Holder {
        static final BuiltinSettings SETTINGS = new BuiltinSettings(BuiltinCatalog.load());
    }

    public static BuiltinSettings instance() { return Holder.SETTINGS; }

    public static ConfigValue<Boolean> flag(String owner, String key) {
        return instance().lookup(owner, key);
    }

    private record Bound(String owner, ConfigValue<Boolean> value) {}
    private final Map<String, Bound> flags = new LinkedHashMap<>();
    public final ModConfig config = ModConfig.create("fishmodloader.json", Constants.FML_CONFIG_VERSION);
    public final ConfigValue<Boolean> tntFix;
    public final ConfigValue<Boolean> allowClientMods;
    public final ConfigValue<Boolean> debug;
    public final ConfigValue<Boolean> profileStartup;
    public final ConfigValue<Boolean> devEnv;
    public final ConfigValue<Boolean> printEntityDamageInfo;
    public final ConfigValue<Boolean> printClassloadInfo;
    public final ConfigValue<File> dumpPath;
    public final ConfigValue<String> dumpPrefix;
    public final ConfigValue<Boolean> dumpClass;

    // Also used by the index generator. Do not register files or initialize FishLoader here.
    BuiltinSettings(BuiltinCatalog catalog) {
        var pending = new LinkedHashMap<String, Setting>();
        catalog.modules().stream().sorted(Comparator.comparing(BuiltinModule::id))
                .flatMap(module -> module.settings().stream()).forEach(setting -> {
                    var previous = pending.putIfAbsent(setting.key(), setting);
                    if (previous != null) throw conflict(setting, previous.owner(), previous.key());
                });

        // Bind the compatibility fields in their original file and editor order.
        tntFix = bindRequired(pending, "fish-fixes", "Fix.TNTFix");
        allowClientMods = config.define("Server.allowClientMods", true, ValueCodec.BOOLEAN)
                .comment("允许客户端使用客户端模组(如坐标器)");
        debug = config.define("Debug.debug", false, ValueCodec.BOOLEAN)
                .comment("开启调试模式");
        profileStartup = config.define("Debug.profileStartup", false, ValueCodec.BOOLEAN)
                .comment("记录启动阶段和模组入口耗时").requiresRestart();
        devEnv = config.define("Debug.dev_env", true, ValueCodec.BOOLEAN)
                .comment("开发环境下自动开启MITE的DEV模式");
        printEntityDamageInfo = config.define("Debug.print_entity_damage_info", true, ValueCodec.BOOLEAN)
                .comment("输出实体受到伤害信息");
        printClassloadInfo = config.define("Debug.printClassloadInfo", false, ValueCodec.BOOLEAN)
                .comment("输出类加载信息");
        dumpPath = config.define("Debug.DumpClass.dumpPath", new File(".", ".mixin.out"), ValueCodec.FILE)
                .comment("类文件输出目录");
        dumpPrefix = config.define("Debug.DumpClass.dumpPrefix", "net.minecraft", ValueCodec.STRING)
                .comment("导出类文件包名所需前缀");
        dumpClass = config.define("Debug.DumpClass.dumpClass", false, ValueCodec.BOOLEAN)
                .comment("输出Mixin处理后的类文件");
        pending.values().forEach(this::bind);
    }

    private ConfigValue<Boolean> bindRequired(Map<String, Setting> pending, String owner, String key) {
        var setting = pending.remove(key);
        if (setting == null) throw new IllegalArgumentException(owner + "/builtin.json: missing setting " + key);
        if (!setting.owner().equals(owner)) throw conflict(setting, owner, key);
        return bind(setting);
    }

    private ConfigValue<Boolean> bind(Setting setting) {
        String key = setting.key();
        if (key.equals("Debug.DumpClass") || key.startsWith("Debug.DumpClass.")) {
            throw conflict(setting, Constants.MOD_ID, "Debug.DumpClass");
        }
        ConfigValue<Boolean> value;
        try {
            value = config.define(key, setting.initial(), ValueCodec.BOOLEAN).comment(setting.comment());
        } catch (IllegalArgumentException e) {
            for (var entry : flags.entrySet()) {
                String other = entry.getKey();
                if (key.startsWith(other + ".") || other.startsWith(key + ".")) {
                    throw conflict(setting, entry.getValue().owner(), other);
                }
            }
            throw new IllegalArgumentException(setting.owner() + "/builtin.json: invalid setting " + key
                    + " in " + config.path() + " (" + Constants.MOD_ID + "): " + e.getMessage(), e);
        }
        flags.put(key, new Bound(setting.owner(), value));
        return value;
    }

    private static IllegalArgumentException conflict(Setting setting, String owner, String key) {
        return new IllegalArgumentException(setting.owner() + "/builtin.json: setting " + setting.key()
                + " conflicts with " + owner + " setting " + key);
    }

    ConfigValue<Boolean> lookup(String owner, String key) {
        var bound = flags.get(key);
        if (bound == null || !bound.owner().equals(owner)) {
            throw new IllegalArgumentException(owner + "/builtin.json does not declare " + key);
        }
        return bound.value();
    }
}
