package smoke;

import net.xiaoyu233.fml.FishLoader;
import net.xiaoyu233.fml.FishModLoader;
import net.xiaoyu233.fml.ModResourceManager;
import net.xiaoyu233.fml.relaunch.Bootstrap;
import net.xiaoyu233.fml.relaunch.Launch;
import net.xiaoyu233.fml.util.PackageLoader;
import org.moddedmite.fishloader.api.Loader;
import org.moddedmite.fishloader.smoke.MixinBaseline;
import org.moddedmite.fishloader.smoke.SaveBaseline;
import org.spongepowered.asm.mixin.Mixin;

import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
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
        for (String resource : List.of("org/junit/jupiter/api/Test.class", "org/assertj/core/api/Assertions.class",
                "org/junitpioneer/jupiter/SetSystemProperty.class", "net/bytebuddy/ByteBuddy.class",
                "org/moddedmite/fishloader/testing/JarBuilder.class")) {
            if (libraries.getResource(resource) != null) {
                throw new AssertionError("Test dependency on " + side + " classpath: " + resource);
            }
        }
        boolean client = "client".equals(side);
        if (libraries.getResource("org/lwjgl/opengl/Display.class") != null
                || libraries.getResource("net/java/games/input/Controller.class") != null
                || (libraries.getResource("org/lwjglx/opengl/Display.class") != null) != client
                || (libraries.getResource("org/lwjgl/sdl/SDLInit.class") != null) != client) {
            throw new AssertionError("Incorrect graphics libraries on " + side);
        }
        checkMixinDiscovery();
        Bootstrap.launch("smoke.LaunchProbe$Target", args, "server".equals(side));
        // Require the target to have run to completion inside Knot.
        if (!side.equals(Launch.blackboard.get("probe.completed"))) {
            throw new AssertionError("Launch probe did not complete on " + side);
        }
    }

    private static void checkMixinDiscovery() {
        ClassLoader loader = LaunchProbe.class.getClassLoader();
        var baseline = MixinBaseline.read();
        for (String pkg : MixinBaseline.ROOTS) {
            var expected = baseline.stream().map(MixinBaseline::mixin)
                    .filter(name -> name.startsWith(pkg + ".")).distinct().toList();
            var compiled = new ArrayList<String>();
            for (String root : System.getProperty("probe.classes").split(File.pathSeparator)) {
                Path dir = Path.of(root).resolve(pkg.replace('.', '/'));
                compiled.addAll(PackageLoader.findClassByDirectory(pkg, dir.toString(), loader, Mixin.class));
            }
            MixinBaseline.check("Classes " + pkg, expected, compiled);
            if (System.getProperty("probe.builtin") != null && pkg.equals("org.moddedmite.fishloader")) {
                expected = new ArrayList<>(expected);
                expected.add("org.moddedmite.fishloader.builtin.probe.game.mixin.TargetMixin");
            }
            MixinBaseline.check("JAR " + pkg, expected, PackageLoader.getClasses(pkg, loader, Mixin.class));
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
            checkAccessor("net.minecraft.EntityLivestock", "EntityLivestockAccessor");
            load("net.minecraft.server.MinecraftServer");
            if (!FishLoader.isServer()) {
                load("net.minecraft.client.main.Main");
                load("net.minecraft.FontRenderer");
                load("net.minecraft.NetClientHandler");
            }

            if (FishLoader.hasMod("fishloader_lifecycle_probe")) {
                LoaderProbe.verify();
                LifecycleProbe.verify(side);
                if (System.getProperty("probe.builtin") != null) checkBuiltin(side);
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

        private static void checkBuiltin(String side) throws Exception {
            boolean enabled = Boolean.getBoolean("probe.builtin");
            var calls = Launch.blackboard.get("builtin.calls");
            String target = "org.moddedmite.fishloader.builtin.probe.game.Target";
            checkGameClass(target);
            if (!java.util.Objects.equals(calls, enabled ? "preLaunch,main," + side : null)
                    || !load(target).getMethod("active").invoke(null).equals(enabled)) {
                throw new AssertionError("Incorrect builtin entrypoints or Mixin: " + calls);
            }
            String id = "fish-probe";
            if (!org.moddedmite.fishloader.builtin.BuiltinSettings.flag(id, "Probe.enabled").defaultValue()) {
                throw new AssertionError("Fixture setting missing");
            }
            var mods = FishLoader.getModsMap();
            if (FishLoader.hasMod(id) != enabled || mods.containsKey(id) != enabled
                    || FishLoader.getModContainer(id).isPresent() != enabled
                    || FishLoader.getBuiltinMods().stream().filter(m -> m.metadata.getId().equals(id)).count() != (enabled ? 1 : 0)) {
                throw new AssertionError("Unexpected builtin registration " + mods.keySet());
            }
            if (enabled && (!mods.get(id).getCodeSourcePaths().equals(mods.get("fishloader").getCodeSourcePaths())
                    || !mods.get(id).getMetadata().getVersion().getFriendlyString().equals(FishLoader.VERSION))) {
                throw new AssertionError("Builtin did not share loader origin and version");
            }
            var sources = ModResourceManager.resourceSources().stream().map(m -> m.getMetadata().getId()).toList();
            boolean mounted = enabled && !FishLoader.isServer();
            var expected = new ArrayList<String>();
            if (!FishLoader.isServer()) {
                expected.add("fishloader");
                if (mounted) expected.add(id);
                expected.add("fishloader_lifecycle_probe");
            }
            if (ModResourceManager.getNamespaces().contains(id) != mounted || !sources.equals(expected)) {
                throw new AssertionError("Unexpected builtin resource source " + sources);
            }
            if (!FishLoader.isServer()) checkPrivatePack(mounted);
        }

        private static void checkPrivatePack(boolean mounted) throws Exception {
            var packs = net.xiaoyu233.fml.reload.utils.ModResourcePack.discover();
            var names = packs.stream().map(net.xiaoyu233.fml.reload.utils.ModResourcePack::getPackName).toList();
            var marker = new net.minecraft.ResourceLocation("fish-probe", "marker.txt", false);
            if (!names.equals(mounted ? List.of("fishloader", "fish-probe") : List.of("fishloader"))
                    || marker.exists() != mounted || packs.getFirst().resourceExists(marker)) {
                throw new AssertionError("Unexpected private packs " + names);
            }
            if (mounted) {
                try (var input = packs.getLast().getInputStream(marker)) {
                    if (!new String(input.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).strip().equals("private asset")) {
                        throw new AssertionError("Wrong private resource");
                    }
                }
            }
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

        private static void checkAccessor(String target, String name) throws ReflectiveOperationException {
            String api = "net.xiaoyu233.fml.reload.transform.util." + name;
            checkMixin(target, api);
            Class<?> type = load(target);
            for (var method : load(api).getDeclaredMethods()) {
                var implementation = type.getMethod(method.getName(), method.getParameterTypes());
                if (implementation.getDeclaringClass() != type || implementation.getReturnType() != method.getReturnType()) {
                    throw new AssertionError("Missing public target method for " + method);
                }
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
