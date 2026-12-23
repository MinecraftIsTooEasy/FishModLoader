package smoke;

import net.xiaoyu233.fml.FishLoader;
import net.xiaoyu233.fml.config.Configs;
import net.xiaoyu233.fml.config.LoaderConfig;
import org.moddedmite.fishloader.builtin.BuiltinSettings;
import org.moddedmite.fishloader.builtin.fixes.FixSettings;

import java.nio.file.Files;

@SuppressWarnings("deprecation")
public final class BuiltinSettingsProbe {
    public static void main(String[] args) throws Exception {
        Class.forName(args[0]);
        var file = LoaderConfig.INSTANCE.path();
        if (Files.exists(file) || !FishLoader.getAllConfigRegistries().isEmpty() || !FixSettings.fixTnt()
                || LoaderConfig.TNT_FIX != BuiltinSettings.flag("fish-fixes", "Fix.TNTFix")
                || Configs.CONFIG != FishLoader.CONFIG_REGISTRY.getRoot()) {
            throw new AssertionError("First access initialized inconsistent settings: " + args[0]);
        }
        Files.createDirectories(file.getParent());
        Files.writeString(file, "{\"Fix\":{\"TNTFix\":false,\"extra\":42}}");
        FishLoader.loadConfig();
        FishLoader.loadConfig();
        if (FixSettings.fixTnt() || Configs.Fix.TNT_FIX.get() || !Files.readString(file).contains("extra")
                || FishLoader.getAllConfigRegistries().size() != 1) throw new AssertionError("Load or registration");
        Configs.Fix.TNTFix.set(true);
        if (!FixSettings.fixTnt() || !LoaderConfig.TNT_FIX.get()) throw new AssertionError("Disconnected old field");
        FishLoader.reloadAllConfigs();
        if (FixSettings.fixTnt()) throw new AssertionError("Cached old value");
    }
}
