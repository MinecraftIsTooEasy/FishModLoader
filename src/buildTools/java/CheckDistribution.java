import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.jar.JarFile;

/** Inspect only the three deliverables, never publish the build directory or its private game inputs. */
public final class CheckDistribution {
    private static final String FML = "net/xiaoyu233/fml/";
    private static final String LAUNCHER = "net.xiaoyu233.fml.relaunch.DevLaunchInjector";

    public static void main(String[] args) throws IOException {
        try (var game = new JarFile(args[0]); var thin = new JarFile(args[1]);
             var bundled = new JarFile(args[2]); var sources = new JarFile(args[3])) {
            for (var jar : List.of(thin, bundled, sources)) {
                inspect(jar, game);
                for (var entry : List.of("mappings.tiny", "fishmodloader.accesswidener", "assets/fishloader/lang/en_US.lang",
                        "assets/fishloader/lang/zh_CN.lang", "META-INF/services/org.spongepowered.asm.service.IMixinService")) {
                    require(jar, entry);
                }
            }
            for (var jar : List.of(thin, bundled)) {
                var constants = new ClassNode();
                new ClassReader(read(jar, FML + "util/Constants.class")).accept(constants, ClassReader.SKIP_CODE);
                if (constants.fields.stream().noneMatch(f -> f.name.equals("VERSION") && args[4].equals(f.value))) {
                    throw new IOException("Incorrect Constants.VERSION in " + jar.getName());
                }
                for (String service : List.of("org.spongepowered.asm.service.IMixinService",
                        "org.spongepowered.asm.service.IGlobalPropertyService",
                        "org.spongepowered.tools.obfuscation.service.IObfuscationService", "javax.annotation.processing.Processor")) {
                    String text = new String(read(jar, "META-INF/services/" + service), StandardCharsets.UTF_8);
                    List<String> providers = text.lines().map(s -> s.split("#", 2)[0].trim()).filter(s -> !s.isEmpty()).toList();
                    if (providers.isEmpty()) throw new IOException("No provider for " + service);
                    for (String provider : providers) require(jar, provider.replace('.', '/') + ".class");
                }
            }
            for (String type : List.of("FishLoader", "FishModLoader", "relaunch/DevLaunchInjector",
                    "relaunch/client/Main", "relaunch/server/Main", "relaunch/server/JarMain", "util/BuildVersion")) {
                require(sources, FML + type + ".java");
                require(thin, FML + type + ".class");
            }
            for (var file : thin.stream().toList()) {
                String name = file.getName();
                if (!file.isDirectory() && !name.equals("META-INF/MANIFEST.MF")
                        && !Arrays.equals(read(thin, name), read(bundled, name))) {
                    throw new IOException("Inconsistent loader content: " + name);
                }
            }
            if (!LAUNCHER.equals(bundled.getManifest().getMainAttributes().getValue("Main-Class"))) {
                throw new IOException("Invalid bundled launcher");
            }
            for (var dependency : List.of("org/objectweb/asm/ClassReader.class", "com/google/gson/Gson.class",
                    "net/fabricmc/tinyremapper/TinyRemapper.class", "org/apache/logging/log4j/core/Logger.class",
                    "org/sat4j/pb/SolverFactory.class")) {
                require(bundled, dependency);
                if (thin.getEntry(dependency) != null) throw new IOException("Unexpected shaded class in thin JAR: " + dependency);
            }
        }
        System.out.println("Distribution checks passed");
    }

    private static void inspect(JarFile jar, JarFile game) throws IOException {
        Set<String> seen = new HashSet<>();
        for (var entry : jar.stream().toList()) {
            if (entry.isDirectory()) continue;
            String name = entry.getName();
            String path = name.replaceFirst("^META-INF/versions/[0-9]+/", "");
            if (!seen.add(name) || path.startsWith("net/minecraft/") || path.startsWith("pers/defoliation/")
                    || path.startsWith("assets/minecraft/") || path.startsWith("assets/fishmodloader/")
                    || path.startsWith("smoke/") || path.toLowerCase(Locale.ROOT).endsWith(".jar")
                    || (!path.contains("/") && (path.endsWith(".class") || path.endsWith(".java")))
                    || (game.getEntry(path) != null && !path.startsWith("META-INF/")
                        && Arrays.equals(read(game, path), read(jar, name)))) {
                throw new IOException("Forbidden or duplicate entry " + name + " in " + jar.getName());
            }
        }
    }

    private static void require(JarFile jar, String name) throws IOException {
        var entry = jar.getEntry(name);
        if (entry == null || entry.getSize() == 0) throw new IOException("Missing " + name + " in " + jar.getName());
    }

    private static byte[] read(JarFile jar, String name) throws IOException {
        require(jar, name);
        try (var input = jar.getInputStream(jar.getEntry(name))) {
            return input.readAllBytes();
        }
    }
}
