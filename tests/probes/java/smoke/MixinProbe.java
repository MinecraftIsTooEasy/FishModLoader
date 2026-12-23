package smoke;

import net.xiaoyu233.fml.FishLoader;
import net.xiaoyu233.fml.FishModLoader;
import net.xiaoyu233.fml.ModResourceManager;
import net.xiaoyu233.fml.config.LoaderConfig;
import net.xiaoyu233.fml.relaunch.Bootstrap;
import net.xiaoyu233.fml.relaunch.Launch;
import net.xiaoyu233.fml.relaunch.StartupProfiler;
import net.xiaoyu233.fml.util.PackageLoader;
import org.moddedmite.fishloader.smoke.MixinBaseline;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.mixin.Mixins;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;
import org.spongepowered.asm.mixin.transformer.meta.MixinProxy;
import org.spongepowered.asm.util.Annotations;

import java.io.IOException;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/** Compare declared targets with Mixin's applied set in a fresh Knot JVM for each side. */
public final class MixinProbe {
    public static void main(String[] args) throws Exception {
        Path report = Path.of(System.getProperty("probe.report"));
        if (expectedModules().contains("fish-terrain")) TerrainBudgetProbe.verify();
        Files.createDirectories(report.getParent());
        Files.deleteIfExists(report);
        Bootstrap.launch("smoke.MixinProbe$Target", args, args[0].equals("server"));
        if (!Files.isRegularFile(report)) throw new AssertionError("Mixin probe did not complete");
    }

    private static String detail(Throwable failure) {
        while (failure.getCause() != null) failure = failure.getCause();
        return failure.toString().replace('\t', ' ').replace('\r', ' ').replace('\n', ' ');
    }

    private record Declaration(String name, boolean accessor) {
        void verifyInterface(Class<?> target) throws ReflectiveOperationException {
            if (!accessor) return;
            var loader = target.getClassLoader();
            var api = Class.forName(name, false, loader);
            if (api.getClassLoader() != loader) throw new AssertionError("Accessor bypassed Knot: " + name);
            for (var method : api.getDeclaredMethods()) {
                if (!method.isAnnotationPresent(Accessor.class) && !method.isAnnotationPresent(Invoker.class)) continue;
                if (Modifier.isStatic(method.getModifiers())) {
                    if (!method.isAnnotationPresent(MixinProxy.class)) throw new AssertionError("Missing proxy: " + method);
                } else {
                    var impl = target.getMethod(method.getName(), method.getParameterTypes());
                    if (!api.isAssignableFrom(target) || Modifier.isAbstract(impl.getModifiers())
                            || impl.getReturnType() != method.getReturnType()) {
                        throw new AssertionError("Missing accessor implementation: " + method);
                    }
                }
            }
        }
    }

    private static List<String> discover(ClassLoader loader) throws IOException {
        var declarations = new ArrayList<String>();
        var source = FishLoader.class.getProtectionDomain().getCodeSource().getLocation();
        boolean unpacked = Files.isDirectory(net.fabricmc.loader.impl.util.UrlUtil.LOADER_CODE_SOURCE);
        if (unpacked != (System.getProperty("fishloader.builtinResources") != null)) {
            throw new AssertionError("Unexpected loader source " + source);
        }
        var classes = new ArrayList<String>();
        for (String root : MixinBaseline.ROOTS) {
            classes.addAll(unpacked ? PackageLoader.getClasses(root, FishLoader.class.getClassLoader(), Mixin.class)
                    : PackageLoader.findClassInJar(root, source, Mixin.class));
        }
        for (String name : classes) {
            var node = new ClassNode();
            try (var in = loader.getResourceAsStream(name.replace('.', '/') + ".class")) {
                new ClassReader(in).accept(node, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            }
            var annotation = Annotations.getInvisible(node, Mixin.class);
            List<Type> types = Annotations.getValue(annotation, "value", true);
            List<String> names = Annotations.getValue(annotation, "targets", true);
            var declared = new TreeSet<String>();
            for (Type type : types) declared.add(type.getClassName());
            for (String target : names) declared.add(target.replace('/', '.'));
            if (declared.isEmpty()) throw new AssertionError("No targets for " + name);
            boolean accessor = (node.access & Opcodes.ACC_INTERFACE) != 0 && node.methods.stream().anyMatch(method ->
                    Annotations.getVisible(method, Accessor.class) != null || Annotations.getVisible(method, Invoker.class) != null);
            for (String target : declared) {
                declarations.add(name + " -> " + target + (accessor ? " (accessor)" : ""));
            }
        }
        return declarations;
    }

    private static Set<String> expectedModules() {
        return Set.of(System.getProperty("probe.modules").split(","));
    }

    private static void verifyModule(String id, boolean active) {
        if (FishLoader.hasMod(id) != active || FishLoader.getModContainer(id).isPresent() != active
                || FishLoader.getModsMap().containsKey(id) != active
                || FishLoader.getModsMapForLoginCheck().containsKey(id) || FishLoader.getModsJson().toString().contains(id)
                || ModResourceManager.getNamespaces().contains(id)
                || ModResourceManager.resourceSources().stream().anyMatch(mod -> id.equals(mod.getMetadata().getId()))) {
            throw new AssertionError("Unexpected registry, login or resource visibility for " + id);
        }
    }

    public static final class Target {
        public static void main(String[] args) throws IOException, ClassNotFoundException {
            String side = args[0];
            var env = MixinEnvironment.getCurrentEnvironment();
            if (!env.getSide().name().equalsIgnoreCase(side) || FishLoader.isServer() != side.equals("server")
                    || !env.getOption(MixinEnvironment.Option.DEBUG_INJECTORS)) {
                throw new AssertionError("Incorrect Mixin environment for " + side);
            }
            Mixins.registerErrorHandlerClass(LoaderProbe.StrictMixins.class.getName());
            var loader = Launch.knotLoader.getClassLoader();
            for (String name : List.of("net.xiaoyu233.fml.network.FMLClientProtocol", "net.xiaoyu233.fml.network.LoginModCheck")) {
                if (Class.forName(name, false, loader) != Class.forName(name, false, FishLoader.class.getClassLoader())) {
                    throw new AssertionError("Duplicate handshake API " + name);
                }
            }
            if (Class.forName("net.xiaoyu233.fml.reload.utils.LoginPayload", false, loader).getClassLoader() != loader) {
                throw new AssertionError("Login payload bypassed Knot");
            }
            var pending = List.copyOf(Mixins.getConfigs());
            FishLoader.registerModloaderMixin(loader);
            FishModLoader.registerModloaderMixin(loader);
            if (!pending.equals(List.copyOf(Mixins.getConfigs()))) throw new AssertionError("Repeated platform registration");
            var baseline = MixinBaseline.read();
            MixinBaseline.check("Compiled declarations", baseline.stream()
                    .map(row -> row.mixin() + " -> " + row.target() + (row.accessor() ? " (accessor)" : ""))
                    .toList(), discover(loader));
            var modules = expectedModules();
            for (var id : List.of("fish-mite", "fish-handshake", "fish-id-extend", "fish-resource",
                    "fish-config-ui", "fish-video", "fish-terrain", "fish-skin", "fish-fixes",
                    "fish-debug", "fish-performance", "fish-menu")) {
                verifyModule(id, modules.contains(id));
            }
            if (!modules.contains("fish-fixes") && LoaderConfig.TNT_FIX.get()) {
                throw new AssertionError("Disabling fixes lost the saved TNT setting");
            }
            if (!modules.contains("fish-debug") && (LoaderConfig.DEV_ENV.get() || !StartupProfiler.active()
                    || !LoaderConfig.DUMP_CLASS.get() || !"probe.never".equals(LoaderConfig.DUMP_PREFIX.get()))) {
                throw new AssertionError("Disabling game debug affected loader diagnostics");
            }
            Integer cap = Integer.getInteger("probe.expectCap");
            if (cap != null && !cap.equals(LoaderConfig.FPS_LIMIT.get())) {
                throw new AssertionError("Closing video settings disabled the saved frame cap");
            }
            var targets = new TreeMap<String, List<Declaration>>();
            for (var row : baseline) {
                // Load even targets with no active entry to catch unwanted client injections.
                var expected = targets.computeIfAbsent(row.target(), key -> new ArrayList<>());
                if (row.active(side, modules)) expected.add(new Declaration(row.mixin(), row.accessor()));
            }
            var rows = new ArrayList<String>();
            int passed = 0, failed = 0, uncovered = 0;
            for (var entry : targets.entrySet()) {
                String target = entry.getKey();
                Class<?> type;
                try {
                    type = Class.forName(target, false, loader);
                    if (type.getClassLoader() != loader) throw new AssertionError("Target bypassed Knot");
                    // Force verification and linkage without initializing the game.
                    type.getDeclaredMethods();
                    type.getDeclaredConstructors();
                } catch (ReflectiveOperationException | LinkageError | RuntimeException | AssertionError ex) {
                    ex.printStackTrace();
                    if (entry.getValue().isEmpty()) throw new AssertionError("Cannot verify " + target, ex);
                    for (var mixin : entry.getValue()) {
                        rows.add("FAIL\t" + mixin.name() + "\t" + target + "\t" + detail(ex));
                        failed++;
                    }
                    continue;
                }
                var applied = Mixins.getMixinsForClass(target);
                for (var info : applied) {
                    if (entry.getValue().stream().noneMatch(mixin -> mixin.name().equals(info.getClassName()))) {
                        rows.add("FAIL\t" + info.getClassName() + "\t" + target + "\tUnexpected applied mixin");
                        failed++;
                    }
                }
                for (var mixin : entry.getValue()) {
                    String pair = mixin.name() + "\t" + target;
                    if (applied.stream().noneMatch(info -> mixin.name().equals(info.getClassName()))) {
                        rows.add("UNCOVERED\t" + pair + "\tMissing from applied mixins");
                        uncovered++;
                        continue;
                    }
                    try {
                        mixin.verifyInterface(type);
                        rows.add("PASS\t" + pair + "\t" + (mixin.accessor() ? "accessor" : "applied"));
                        passed++;
                    } catch (ReflectiveOperationException | LinkageError | RuntimeException | AssertionError ex) {
                        ex.printStackTrace();
                        rows.add("FAIL\t" + pair + "\t" + detail(ex));
                        failed++;
                    }
                }
            }
            String summary = side + " Mixin targets=" + targets.size() + " passed=" + passed
                    + " failed=" + failed + " uncovered=" + uncovered;
            System.out.println(summary);
            Path report = Path.of(System.getProperty("probe.report"));
            rows.stream().filter(row -> !row.startsWith("PASS\t")).forEach(System.err::println);
            rows.addFirst("status\tmixin\ttarget\tdetail");
            Files.write(report, rows);
            if (failed + uncovered != 0) throw new AssertionError(summary);
        }
    }
}
