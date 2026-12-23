package smoke;

import net.xiaoyu233.fml.FishLoader;
import net.xiaoyu233.fml.FishModLoader;
import net.xiaoyu233.fml.relaunch.Bootstrap;
import net.xiaoyu233.fml.relaunch.Launch;
import org.moddedmite.fishloader.api.Loader;
import org.moddedmite.fishloader.smoke.SaveBaseline;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

/** Runs in a fresh process for each side. Only the target runs inside Knot. */
public final class LaunchProbe {
    public static void main(String[] args) throws Exception {
        String side = System.getProperty("probe.side");
        if (!Arrays.equals(args, new String[]{"common", side, "cli"}) || !"a=b".equals(System.getProperty("probe.value"))) {
            throw new AssertionError("Incorrect Loom configuration " + Arrays.toString(args));
        }
        ClassLoader libraries = LaunchProbe.class.getClassLoader();
        if (libraries.getResource("org/junit/jupiter/api/Test.class") != null) {
            throw new AssertionError("JUnit on " + side + " classpath");
        }
        boolean client = "client".equals(side);
        if (libraries.getResource("org/lwjgl/opengl/Display.class") != null
                || libraries.getResource("net/java/games/input/Controller.class") != null
                || (libraries.getResource("org/lwjglx/opengl/Display.class") != null) != client
                || (libraries.getResource("org/lwjgl/sdl/SDLInit.class") != null) != client) {
            throw new AssertionError("Incorrect graphics libraries on " + side);
        }
        Bootstrap.launch("smoke.LaunchProbe$Target", args, "server".equals(side));
        // Require the target to have run to completion inside Knot.
        if (!side.equals(Launch.blackboard.get("probe.completed"))) {
            throw new AssertionError("Launch probe did not complete on " + side);
        }
    }

    public static final class Target {
        @SuppressWarnings("deprecation")
        public static void main(String[] args) throws Exception {
            String side = args[1];
            checkClassIdentity();
            if (!FishLoader.getEnvironmentType().name().equalsIgnoreCase(side)
                    || FishModLoader.getEnvironmentType() != FishLoader.getEnvironmentType()
                    || FishModLoader.CONFIG_REGISTRY != FishLoader.CONFIG_REGISTRY
                    || FishModLoader.getAccessWidener() != FishLoader.getAccessWidener()
                    || !FishModLoader.getModsMap().equals(FishLoader.getModsMap())) {
                throw new AssertionError("Inconsistent loader state on " + side);
            }
            var loader = FishLoader.getModContainer("fishloader").orElseThrow();
            var api = Loader.getInstance();
            if (api.getEnvironmentType() != FishLoader.getEnvironmentType()
                    || api.isDevelopmentEnvironment() != FishLoader.isDevelopmentEnvironment()
                    || api.getModContainer("fishloader").orElseThrow() != loader
                    || api.getMappingResolver() != FishLoader.getMappingResolver()) {
                throw new AssertionError("Public API and legacy loader state differ");
            }
            if (!loader.getMetadata().getId().equals("fishloader")
                    || FishModLoader.getModContainer("fishmodloader").orElseThrow() != loader
                    || !FishLoader.hasMod("fishmodloader")) {
                throw new AssertionError("Loader alias does not resolve to the canonical container");
            }
            var loginMods = FishLoader.getModsMapForLoginCheck();
            if (loginMods.containsKey("fishmodloader") || loginMods.remove("fishloader") != loader
                    || FishModLoader.getModsMapForLoginCheck().get("fishloader") != loader) {
                throw new AssertionError("Login checks need independent mod maps");
            }

            Path rawJar = Path.of(System.getProperty("minecraft.path")).toRealPath();
            var mite = FishLoader.getModContainer("mite").orElseThrow();
            Path mapped = mite.getOrigin().getPaths().getFirst();
            String release = mite.getMetadata().getVersion().getFriendlyString();
            if (!mapped.getParent().equals(Path.of(Launch.minecraftHome, ".fish", "remappedJars"))
                    || !mapped.getFileName().toString().matches(release + "-[0-9a-f]{12}[.]jar")) {
                throw new AssertionError("Unexpected MITE cache path " + mapped);
            }
            if (Launch.knotLoader.getCodeSource().contains(rawJar)) {
                throw new AssertionError("Unmapped game JAR leaked onto Knot's classpath");
            }
            if (FishLoader.hasMod("rusted_iron_core")) {
                checkGameClass("net.xiaoyu233.fml.util.IdUtil");
                checkMixin("net.minecraft.CraftingManager", "net.xiaoyu233.fml.reload.transform.util.CraftingManagerInvoker");
                checkMixin("net.minecraft.Block", "net.xiaoyu233.fml.api.block.IBlock");
                checkMixin("net.minecraft.Item", "net.xiaoyu233.fml.api.item.IItem");
            }
            load("net.minecraft.server.MinecraftServer");
            if (!FishLoader.isServer()) {
                load("net.minecraft.client.main.Main");
                load("net.minecraft.FontRenderer");
                load("net.minecraft.NetClientHandler");
            }

            if (FishLoader.hasMod("fishloader_lifecycle_probe")) {
                LoaderProbe.verify();
                LifecycleProbe.verify(side);
                MultiBlockProbe.verify();
                SaveBaseline.verify();
            } else {
                if (!FishLoader.hasMod("rusted_iron_core") || !FishLoader.hasEntrypoints("registry")) {
                    throw new AssertionError("RIC discovery failed");
                }
                checkMixin("net.minecraft.CreativeTabs", "huix.glacier.api.extension.creativetab.ICreativeTabs");
                checkMixin("net.minecraft.ServerPlayer", "moddedmite.rustedironcore.api.player.ServerPlayerAPI");
                if (!FishLoader.isServer()) {
                    checkMixin("net.minecraft.EntityClientPlayerMP", "moddedmite.rustedironcore.api.player.ClientPlayerAPI");
                }
                load("smoke.RicProbe").asSubclass(Runnable.class).getConstructor().newInstance().run();
            }

            load("net.minecraft.NetLoginHandler");
            LoginProbe.verify();
            System.out.println("Launch probe passed on " + side + " " + FishLoader.getModsJson());
            Launch.blackboard.put("probe.completed", side);
        }

        private static void checkClassIdentity() throws ClassNotFoundException {
            var parent = Launch.class.getClassLoader();
            var game = Launch.knotLoader.getClassLoader();
            if (game == parent || Target.class.getClassLoader() != game
                    || Thread.currentThread().getContextClassLoader() != game) {
                throw new AssertionError("Launch target must run in Knot");
            }
            for (String name : List.of("net.xiaoyu233.fml.FishLoader", "net.xiaoyu233.fml.FishModLoader",
                    "net.xiaoyu233.fml.ModResourceManager", "net.xiaoyu233.fml.config.LoaderConfig",
                    "net.xiaoyu233.fml.relaunch.StartupProfiler", "org.moddedmite.fishloader.diagnostics.LoaderLog",
                    "org.moddedmite.fishloader.diagnostics.ClassDumpWriter", "net.xiaoyu233.fml.classloading.Lwjgl3Transformer",
                    "org.moddedmite.fishloader.mapping.RuntimeMappings", "net.xiaoyu233.fml.mapping.FishMappingResolver",
                    "org.moddedmite.fishloader.api.Loader", "org.moddedmite.fishloader.api.internal.LoaderAccess",
                    "net.xiaoyu233.fml.config.ModConfig", "org.moddedmite.fishloader.config.ConfigRegistries",
                    "net.xiaoyu233.fml.config.VideoOption", "net.xiaoyu233.fml.network.FMLClientProtocol",
                    "org.moddedmite.fishloader.config.VideoSettings", "org.moddedmite.fishloader.builtin.BuiltinSettings",
                    "org.moddedmite.fishloader.builtin.DiscoveryPolicy", "net.fabricmc.loader.api.ModContainer")) {
                if (load(name) != Class.forName(name, false, parent)) {
                    throw new AssertionError("Duplicated parent class " + name);
                }
            }
            for (String name : List.of("net.minecraft.Packet2ClientProtocol", "net.xiaoyu233.fml.reload.utils.LoginPayload",
                    "net.xiaoyu233.fml.reload.utils.IdUtil", "net.xiaoyu233.fml.reload.transform.util.EntityLivestockAccessor")) {
                checkGameClass(name);
            }
            if (!FishLoader.isServer()) {
                checkGameClass("net.xiaoyu233.fml.video.VideoScreen");
                checkGameClass("net.xiaoyu233.fml.reload.utils.ModResourcePack");
            }
        }

        private static void checkGameClass(String name) throws ClassNotFoundException {
            if (load(name).getClassLoader() != Launch.knotLoader.getClassLoader()) {
                throw new AssertionError("Game class bypassed Knot " + name);
            }
        }

        private static void checkMixin(String target, String api) throws ClassNotFoundException {
            if (!load(api).isAssignableFrom(load(target))) {
                throw new AssertionError(target + " is missing " + api);
            }
        }

        private static Class<?> load(String name) throws ClassNotFoundException {
            return Class.forName(name, false, Thread.currentThread().getContextClassLoader());
        }
    }
}
