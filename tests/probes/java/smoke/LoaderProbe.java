package smoke;

import com.chocohead.mm.AsmTransformer;
import com.chocohead.mm.api.ClassTinkerers;
import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;
import net.xiaoyu233.fml.FishLoader;
import net.xiaoyu233.fml.LifecyclePhase;
import net.xiaoyu233.fml.mixin.service.MixinService;
import net.xiaoyu233.fml.relaunch.Launch;
import net.xiaoyu233.fml.reload.utils.LoginPayload;
import net.xiaoyu233.fml.util.EnumExtends;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.FieldNode;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.mixin.Mixins;
import org.spongepowered.asm.mixin.extensibility.IMixinConfig;
import org.spongepowered.asm.mixin.extensibility.IMixinErrorHandler;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

public final class LoaderProbe implements PreLaunchEntrypoint {
    private static final String TARGET = "net.xiaoyu233.fmladdon.TransformTarget";
    private static final String PACKET = "net.minecraft.Packet97MultiBlockChange";
    private static boolean started;

    @Override
    public void onPreLaunch() {
        LifecycleProbe.checkPhase(LifecyclePhase.PRE_LAUNCH);
        MixinEnvironment env = MixinEnvironment.getCurrentEnvironment();
        if (started || env.getPhase() != MixinEnvironment.Phase.DEFAULT || env.getSide() != FishLoader.getSide()
                || !(org.spongepowered.asm.service.MixinService.getService() instanceof MixinService)
                || MixinService.getTransformer() == null || env.getActiveTransformer() != MixinService.getTransformer()) {
            throw new AssertionError("Inconsistent Mixin environment at preLaunch");
        }
        started = true;
        EnumExtends.PARTICLE.addEnum("FISH_PROBE");
        Mixins.registerErrorHandlerClass(StrictMixins.class.getName());
        ClassTinkerers.addTransformation(PACKET, node -> {
            var bytes = node.fields.stream().filter(field -> field.name.equals("bytes")).findFirst().orElseThrow();
            if ((bytes.access & Opcodes.ACC_PUBLIC) == 0) throw new AssertionError("Access widener ran too late");
            node.fields.add(new FieldNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL, "marker", "I", null, 97));
        });
    }

    // Optional mixins normally only log failures. Make them fatal in the launch probes.
    public static final class StrictMixins implements IMixinErrorHandler {
        @Override
        public ErrorAction onPrepareError(IMixinConfig config, Throwable cause, IMixinInfo mixin, ErrorAction action) {
            return ErrorAction.ERROR;
        }

        @Override
        public ErrorAction onApplyError(String target, Throwable cause, IMixinInfo mixin, ErrorAction action) {
            return ErrorAction.ERROR;
        }
    }

    static void verify() throws Exception {
        var domains = net.xiaoyu233.fml.ModResourceManager.getNamespaces();
        if (domains != net.xiaoyu233.fml.ModResourceManager.resourceDomains
                || domains != net.xiaoyu233.fml.ModResourceManager.jsonNamespaces
                || domains != net.xiaoyu233.fml.ModResourceManager.getResourceDomains()
                || net.xiaoyu233.fml.config.Configs.Debug.DEVENV != net.xiaoyu233.fml.config.Configs.Debug.DEV_ENV
                || net.xiaoyu233.fml.config.Configs.Fix.TNTFix != net.xiaoyu233.fml.config.Configs.Fix.TNT_FIX) {
            throw new AssertionError("Legacy fields must share loader state");
        }
        var knot = Launch.knotLoader;
        ClassLoader game = knot.getClassLoader();
        ClassLoader parent = FishLoader.class.getClassLoader();
        if (!started || game == parent || Thread.currentThread().getContextClassLoader() != game) {
            throw new AssertionError("Incorrect launch context");
        }
        checkLoader(parent, Launch.class, MixinService.class, MixinEnvironment.class, ClassTinkerers.class,
                PreLaunchEntrypoint.class, FieldNode.class, EnumExtends.class);
        checkLoader(game, LoaderProbe.class, LoginPayload.class);
        var particle = game.loadClass("net.minecraft.EnumParticle");
        if (!java.util.Arrays.asList(particle.getEnumConstants()).contains(particle.getField("FISH_PROBE").get(null))) {
            throw new AssertionError("Missing enum extension from preLaunch");
        }

        if (FishLoader.getModsMap() != FishLoader.getModsMap()) throw new AssertionError("Mod snapshot rebuilt");
        var provider = org.spongepowered.asm.service.MixinService.getService().getBytecodeProvider();
        var raw = provider.getClassNode(PACKET, false);
        var transformed = provider.getClassNode(PACKET.replace('.', '/'), true);
        if (raw.fields.stream().noneMatch(f -> f.name.equals("bytes") && (f.access & Opcodes.ACC_PRIVATE) != 0)
                || transformed.fields.stream().noneMatch(f -> f.name.equals("marker"))) {
            throw new AssertionError("Raw and pre-Mixin bytecode stages are not isolated");
        }
        Class<?> packet = game.loadClass(PACKET);
        Class<?> ref = game.loadClass("com.llamalad7.mixinextras.sugar.ref.LocalRef");
        Class<?> impl = game.loadClass("com.llamalad7.mixinextras.sugar.impl.ref.generated.LocalRefImpl");
        checkLoader(game, ref, impl);
        if (!ref.isAssignableFrom(impl) || game.loadClass(impl.getName()) != impl) {
            throw new AssertionError("Packet97 must reuse Knot's generated LocalRef implementation");
        }
        checkLoader(game, packet, game.loadClass(TARGET));
        for (Class<?> type : new Class<?>[]{packet, LoaderProbe.class, LoginPayload.class}) {
            var source = java.nio.file.Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI()).toRealPath();
            if (!source.equals(knot.findClassCodeSource(type.getName()).orElseThrow())) {
                throw new AssertionError("Mismatched source for " + type);
            }
        }
        if (packet.getField("marker").getInt(null) != 97 || knot.loadIntoTarget(PACKET) != packet) {
            throw new AssertionError("Knot did not reuse the transformed class");
        }
        if (knot.getRawClassBytes("smoke.NonexistentClass") != null) {
            throw new AssertionError("Unexpected bytes for missing class");
        }
        try {
            knot.initializeTransformers(new AsmTransformer());
            throw new AssertionError("Knot allowed transformer reinitialization");
        } catch (IllegalStateException expected) {
            if (!expected.getMessage().contains("twice")) throw expected;
        }
    }

    private static void checkLoader(ClassLoader expected, Class<?>... classes) {
        for (Class<?> type : classes) {
            if (type.getClassLoader() != expected) {
                throw new AssertionError(type + " loaded by " + type.getClassLoader() + ", expected " + expected);
            }
        }
    }
}
