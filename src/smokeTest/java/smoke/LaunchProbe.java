package smoke;

import net.xiaoyu233.fml.FishLoader;
import net.xiaoyu233.fml.FishModLoader;
import net.xiaoyu233.fml.relaunch.Bootstrap;
import net.xiaoyu233.fml.relaunch.Launch;
import net.xiaoyu233.fml.util.PackageLoader;
import org.spongepowered.asm.mixin.Mixin;

import java.nio.file.Path;
import java.util.Arrays;

/** Runs in a fresh process for each side. Only the target runs inside Knot. */
public final class LaunchProbe {
    public static void main(String[] args) throws Exception {
        String side = System.getProperty("probe.side");
        if (!Arrays.equals(args, new String[]{"common", side, "cli"}) || !"a=b".equals(System.getProperty("probe.value"))) {
            throw new AssertionError("Incorrect Loom configuration " + Arrays.toString(args));
        }
        ClassLoader libraries = LaunchProbe.class.getClassLoader();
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
        String pkg = "net.xiaoyu233.fml.reload.transform";
        Path dir = Path.of(System.getProperty("probe.classes")).resolve(pkg.replace('.', '/'));
        ClassLoader loader = LaunchProbe.class.getClassLoader();
        var unpacked = PackageLoader.findClassByDirectory(pkg, dir.toString(), loader, Mixin.class);
        var packaged = PackageLoader.getClasses(pkg, loader, Mixin.class);
        if (packaged.isEmpty() || !packaged.stream().sorted().toList().equals(unpacked.stream().sorted().toList())) {
            throw new AssertionError("Mixin discovery differs between classes and JAR");
        }
    }

    public static final class Target {
        @SuppressWarnings("deprecation")
        public static void main(String[] args) throws Exception {
            String side = args[1];
            if (!FishLoader.getEnvironmentType().name().equalsIgnoreCase(side)
                    || FishModLoader.getEnvironmentType() != FishLoader.getEnvironmentType()
                    || FishModLoader.CONFIG_REGISTRY != FishLoader.CONFIG_REGISTRY
                    || FishModLoader.getAccessWidener() != FishLoader.getAccessWidener()
                    || !FishModLoader.getModsMap().equals(FishLoader.getModsMap())) {
                throw new AssertionError("Inconsistent loader state on " + side);
            }
            var loader = FishLoader.getModContainer("fishloader").orElseThrow();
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
                    || !mapped.getFileName().toString().matches("MITE-R" + release + "-[0-9a-f]{12}[.]jar")) {
                throw new AssertionError("Unexpected MITE cache path " + mapped);
            }
            if (Launch.knotLoader.getCodeSource().contains(rawJar)) {
                throw new AssertionError("Unmapped game JAR leaked onto Knot's classpath");
            }
            checkMixin("net.minecraft.Block", "net.xiaoyu233.fml.api.block.IBlock");
            checkMixin("net.minecraft.Item", "net.xiaoyu233.fml.api.item.IItem");
            checkAccessor("net.minecraft.EntityLivestock", "EntityLivestockAccessor");
            checkAccessor("net.minecraft.CraftingManager", "CraftingManagerInvoker");
            load("net.minecraft.server.MinecraftServer");
            if (!FishLoader.isServer()) {
                load("net.minecraft.client.main.Main");
                load("net.minecraft.FontRenderer");
                load("net.minecraft.NetClientHandler");
            }

            if (FishLoader.hasMod("fishloader_lifecycle_probe")) {
                LoaderProbe.verify();
                LifecycleProbe.verify(side);
                RegistrationProbe.verify();
                MultiBlockProbe.verify();
                if (FishLoader.isServer()) RecipeProbe.verify();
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
