package smoke;

import net.xiaoyu233.fml.FishLoader;
import net.xiaoyu233.fml.FishModLoader;
import net.xiaoyu233.fml.classloading.dump.ClassDumper;
import net.xiaoyu233.fml.classloading.dump.DumpStage;
import net.xiaoyu233.fml.config.Configs;
import net.xiaoyu233.fml.config.LoaderConfig;
import net.xiaoyu233.fml.config.ModConfig;
import org.moddedmite.fishloader.builtin.BuiltinSettings;
import org.moddedmite.fishloader.builtin.debug.DebugSettings;
import org.moddedmite.fishloader.builtin.fixes.FixSettings;
import org.moddedmite.fishloader.builtin.handshake.HandshakeSettings;
import org.moddedmite.fishloader.config.VideoSettings;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;

@SuppressWarnings("deprecation")
public final class BuiltinSettingsProbe {
    public static void main(String[] args) throws Exception {
        Class.forName(args[0]);
        if (args[0].equals(ModConfig.class.getName())) {
            checkEarlyRegistration();
            return;
        }
        if (args[0].equals(ClassDumper.class.getName())) {
            checkDiagnostics();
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

    private static void checkDiagnostics() throws Exception {
        String name = BuiltinSettingsProbe.class.getName();
        byte[] bytes;
        try (var in = BuiltinSettingsProbe.class.getResourceAsStream("BuiltinSettingsProbe.class")) {
            bytes = in.readAllBytes();
        }
        var file = LoaderConfig.INSTANCE.path();
        Files.createDirectories(file.getParent());
        Files.writeString(file, """
                {"Debug":{"debug":true,"DumpClass":{"dumpPrefix":"smoke.","dumpPath":"first",
                "dumpStages":{"ACCESS_WIDENER":true,"MIXIN":false}}}}
                """);
        FishLoader.loadConfig();
        ClassDumper.dumpClassStaged(bytes, name, DumpStage.ACCESS_WIDENER);
        ClassDumper.dumpClassStaged(bytes, name, DumpStage.MIXIN);
        ClassDumper.dumpClassStaged(bytes, "other.Probe", DumpStage.ACCESS_WIDENER);
        if (!Arrays.equals(bytes, Files.readAllBytes(Path.of("first/access_widener/smoke/BuiltinSettingsProbe.class")))
                || Files.exists(Path.of("first/mixin")) || Files.exists(Path.of("first/access_widener/other"))) {
            throw new AssertionError("Incorrect dump stage or prefix");
        }
        Files.writeString(file, """
                {"Debug":{"debug":true,"DumpClass":{"dumpPrefix":"smoke.","dumpPath":"second",
                "dumpStages":{"ACCESS_WIDENER":false,"MIXIN":true}}}}
                """);
        FishModLoader.reloadAllConfigs();
        var node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        ClassDumper.dumpClassStaged(node, name, DumpStage.MIXIN);
        ClassDumper.dumpClassStaged(bytes, name, DumpStage.ACCESS_WIDENER);
        var output = Path.of("second/mixin/smoke/BuiltinSettingsProbe.class");
        if (!new ClassReader(Files.readAllBytes(output)).getClassName().equals(node.name)
                || Files.exists(Path.of("second/access_widener"))) throw new AssertionError("Stale dump settings");
        Configs.Debug.DEBUG.set(false);
        ClassDumper.dumpClassStaged(bytes, "smoke.Disabled", DumpStage.MIXIN);
        if (Files.exists(output.resolveSibling("Disabled.class"))) throw new AssertionError("Dumped with debug disabled");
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
