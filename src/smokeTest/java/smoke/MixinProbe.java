package smoke;

import net.xiaoyu233.fml.FishLoader;
import net.xiaoyu233.fml.relaunch.Bootstrap;
import net.xiaoyu233.fml.relaunch.Launch;
import net.xiaoyu233.fml.util.PackageLoader;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.mixin.Mixins;
import org.spongepowered.asm.mixin.injection.struct.InjectionInfo;
import org.spongepowered.asm.util.Annotations;

import java.io.IOException;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Exercise the packaged transformer in an isolated JVM without running game class initializers. */
public final class MixinProbe {
    public static void main(String[] args) throws Exception {
        Bootstrap.launch("smoke.MixinProbe$Target", args, args[0].equals("server"));
        if (!args[0].equals(Launch.blackboard.get("audit.completed"))) throw new AssertionError("Incomplete Mixin audit");
    }

    public static final class Target {
        public static void main(String[] args) throws IOException {
            if (!FishLoader.getEnvironmentType().name().equalsIgnoreCase(args[0])
                    || !MixinEnvironment.getCurrentEnvironment().getOption(MixinEnvironment.Option.DEBUG_INJECTORS)) {
                throw new AssertionError("Expected strict injection checks on " + args[0]);
            }
            ClassLoader loader = Thread.currentThread().getContextClassLoader();
            var mixins = PackageLoader.getClasses("net.xiaoyu233.fml.reload.transform", loader, Mixin.class);
            if (mixins.isEmpty()) throw new AssertionError("No loader mixins found");
            List<Throwable> failures = new ArrayList<>();
            int required = 0, optional = 0, inherited = 0;
            Path report = Path.of(args[1]);
            Files.createDirectories(report.getParent());
            try (var out = new PrintWriter(Files.newBufferedWriter(report))) {
                for (String mixin : mixins.stream().sorted().toList()) {
                    String target = "<unresolved>";
                    try {
                        ClassNode node = readMixin(mixin, loader);
                        target = targetOf(node);
                        String internalName = target.replace('.', '/');
                        Class<?> type = Class.forName(target, false, loader);
                        if (type.getClassLoader() != loader) throw new AssertionError("Bypassed Knot");
                        // In the bundled Mixin implementation postApply records the mixin on its own ClassInfo.
                        var applied = Mixins.getMixinsForClass(mixin).stream().filter(info ->
                                info.getClassName().equals(mixin) && info.getTargetClasses().contains(internalName))
                                .findFirst().orElseThrow(() -> new AssertionError("No successful postApply"));
                        out.println("PASS " + mixin + " -> " + target);
                        for (var method : node.methods) {
                            var injector = InjectionInfo.getInjectorAnnotation(applied, method);
                            if (injector == null) continue;
                            int require = Annotations.getValue(injector, "require", -1);
                            int expect = Annotations.getValue(injector, "expect", 1);
                            if (require > 0) required++;
                            else if (require == 0) optional++;
                            else inherited++;
                            out.printf("  %s%s require=%s expect=%d%n", method.name, method.desc,
                                    require < 0 ? "default" : Integer.toString(require), expect);
                        }
                    } catch (LinkageError | Exception | AssertionError failure) {
                        failures.add(failure);
                        out.println("FAIL " + mixin + " -> " + target + ": " + failure);
                    }
                }
                out.printf("%s: %d mixins, %d failed%n", args[0], mixins.size(), failures.size());
                out.printf("Injector declarations on applied mixins: %d required, %d optional, %d default%n",
                        required, optional, inherited);
                if (out.checkError()) throw new IOException("Cannot write " + report);
            }
            if (!failures.isEmpty()) {
                var error = new AssertionError(failures.size() + " mixins failed. See " + report);
                failures.forEach(error::addSuppressed);
                throw error;
            }
            System.out.println("Mixin audit passed on " + args[0] + ": " + mixins.size());
            Launch.blackboard.put("audit.completed", args[0]);
        }

        private static ClassNode readMixin(String mixin, ClassLoader loader) throws IOException {
            ClassNode node = new ClassNode();
            try (var in = loader.getResourceAsStream(mixin.replace('.', '/') + ".class")) {
                new ClassReader(in).accept(node, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            }
            return node;
        }

        private static String targetOf(ClassNode node) {
            var annotation = Annotations.getInvisible(node, Mixin.class);
            List<Type> classes = Annotations.getValue(annotation, "value", true);
            List<String> names = Annotations.getValue(annotation, "targets", true);
            // A single postApply cannot prove that multiple targets succeeded.
            if (classes.size() + names.size() != 1) throw new AssertionError("Expected a single target for " + node.name);
            return classes.isEmpty() ? names.getFirst() : classes.getFirst().getClassName();
        }
    }
}
