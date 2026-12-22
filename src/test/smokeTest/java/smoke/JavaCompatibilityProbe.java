package smoke;

import net.xiaoyu233.fml.relaunch.JavaVersionCheck;

import java.io.DataInputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.jar.JarFile;

public final class JavaCompatibilityProbe {
    private static final String PACKAGE = "net.xiaoyu233.fml.relaunch.";
    private static final List<String> LAUNCHERS = List.of("client.Main", "server.Main", "server.JarMain", "DevLaunchInjector");

    public static void main(String[] args) throws Exception {
        JavaVersionCheck.check(true);
        if (JavaVersionCheck.getJavaMajorVersion() != Runtime.version().feature()) throw new AssertionError("Java version");
        try (JarFile jar = new JarFile(args[0])) {
            String main = jar.getManifest().getMainAttributes().getValue("Main-Class");
            if (!main.equals(PACKAGE + "DevLaunchInjector")) throw new AssertionError(main);
            for (String name : LAUNCHERS) checkVersion(jar, name, 52);
            checkVersion(jar, "Bootstrap", 52);
            checkVersion(jar, "JavaVersionCheck", 52);
            checkVersion(jar, "Launch", 69);
            checkVersion(jar, "DevLaunch", 69);
        }
        for (int i = 1; i < args.length; i += 2) {
            Path java = Path.of(args[i + 1], "bin", "java");
            for (String name : LAUNCHERS) checkMessage(java, args[i], args[0], name);
            System.out.println("Java " + args[i] + " launcher checks passed");
        }
        if (args.length == 1) System.out.println("No legacy JVMs supplied. Set JAVA8_HOME, JAVA17_HOME or JAVA21_HOME for runtime checks.");
        System.out.println("Java " + Runtime.version().feature() + " and packaged bytecode checks passed");
    }

    private static void checkVersion(JarFile jar, String name, int expected) throws Exception {
        var entry = jar.getJarEntry((PACKAGE + name).replace('.', '/') + ".class");
        try (var in = new DataInputStream(jar.getInputStream(entry))) {
            if (in.readInt() != 0xCAFEBABE || in.readUnsignedShort() != 0 || in.readUnsignedShort() != expected) {
                throw new AssertionError("Unexpected bytecode version for " + name);
            }
        }
    }

    private static void checkMessage(Path java, String version, String jar, String launcher) throws Exception {
        List<String> cmd = new ArrayList<>(List.of(java.toString(), "-Djava.awt.headless=true", "-Duser.language=en"));
        if (launcher.equals("DevLaunchInjector")) cmd.addAll(List.of("-jar", jar));
        else cmd.addAll(List.of("-cp", jar, PACKAGE + launcher));
        var child = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        if (!child.waitFor(15, TimeUnit.SECONDS)) {
            child.destroyForcibly();
            throw new AssertionError("Hung launcher " + launcher);
        }
        String output = new String(child.getInputStream().readAllBytes());
        if (child.exitValue() != 1 || !output.contains("FishLoader requires Java 25")
                || !output.contains("Detected Java version: Java " + version + " (")
                || output.contains("UnsupportedClassVersionError")) {
            throw new AssertionError(launcher + " on Java " + version + ": " + output);
        }
    }
}
