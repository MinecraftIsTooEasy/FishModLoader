package smoke;

import net.xiaoyu233.fml.FishLoader;
import net.xiaoyu233.fml.FishModLoader;
import net.xiaoyu233.fml.config.ModConfig;
import net.xiaoyu233.fml.config.Configs;
import net.xiaoyu233.fml.config.LoaderConfig;
import org.moddedmite.fishloader.builtin.BuiltinSettings;
import org.moddedmite.fishloader.builtin.debug.DebugSettings;
import org.moddedmite.fishloader.builtin.fixes.FixSettings;
import org.moddedmite.fishloader.builtin.handshake.HandshakeSettings;
import org.moddedmite.fishloader.config.VideoSettings;

import java.nio.file.Files;
import java.util.concurrent.atomic.AtomicInteger;

@SuppressWarnings("deprecation")
public final class BuiltinSettingsProbe {
    public static void main(String[] args) throws Exception {
        Class.forName(args[0]);
        if (args[0].equals(ModConfig.class.getName())) {
            checkEarlyRegistration();
            return;
        }
        var file = LoaderConfig.INSTANCE.path();
        if (Files.exists(file) || !FishLoader.getAllConfigRegistries().isEmpty() || !FixSettings.fixTnt()
                || Files.exists(VideoSettings.VIDEO.path()) || VideoSettings.FPS_LIMIT != LoaderConfig.FPS_LIMIT
                || LoaderConfig.TNT_FIX != BuiltinSettings.flag("fish-fixes", "Fix.TNTFix")
                || Configs.CONFIG != FishLoader.CONFIG_REGISTRY.getRoot()) {
            throw new AssertionError("First access initialized inconsistent settings: " + args[0]);
        }
        Files.createDirectories(file.getParent());
        Files.writeString(file, """
                {"Fix":{"TNTFix":false,"extra":42},"Server":{"allowClientMods":false},
                 "Debug":{"dev_env":false,"print_entity_damage_info":false}}
                """);
        FishLoader.loadConfig();
        FishLoader.loadConfig();
        if (FixSettings.fixTnt() || Configs.Fix.TNT_FIX.get() || !Files.readString(file).contains("extra")
                || FishLoader.getAllConfigRegistries().size() != 1) throw new AssertionError("Load or registration");
        if (DebugSettings.devEnv() || DebugSettings.printEntityDamageInfo() || HandshakeSettings.allowClientMods()
                || Configs.Debug.DEVENV != Configs.Debug.DEV_ENV) throw new AssertionError("Disconnected module settings");
        Configs.Debug.DEVENV.set(true);
        Configs.Debug.PRINT_ENTITY_DAMAGE_INFO.set(true);
        Configs.Server.ALLOW_CLIENT_MODS.set(true);
        if (!DebugSettings.devEnv() || !DebugSettings.printEntityDamageInfo() || !HandshakeSettings.allowClientMods()) {
            throw new AssertionError("Disconnected old settings");
        }
        Configs.Fix.TNTFix.set(true);
        if (!FixSettings.fixTnt() || !LoaderConfig.TNT_FIX.get()) throw new AssertionError("Disconnected old field");
        FishLoader.reloadAllConfigs();
        if (FixSettings.fixTnt() || DebugSettings.devEnv() || DebugSettings.printEntityDamageInfo()
                || HandshakeSettings.allowClientMods()) throw new AssertionError("Cached old value");
    }

    private static void checkEarlyRegistration() {
        var calls = new AtomicInteger();
        var early = ModConfig.create("early.json", 1).onReload(calls::incrementAndGet);
        if (!early.register().successful()) throw new AssertionError("Early registration failed");
        var registry = FishModLoader.getAllConfigRegistries().getFirst();
        FishModLoader.addConfigRegistry(registry);
        FishLoader.loadConfig();
        FishModLoader.reloadAllConfigs();
        var entries = FishLoader.getAllConfigRegistries();
        if (calls.get() != 2 || entries.size() != 2 || entries.getFirst() != registry
                || entries.getLast() != FishLoader.CONFIG_REGISTRY) {
            throw new AssertionError("Registration lost or duplicated during Loader initialization");
        }
    }
}
