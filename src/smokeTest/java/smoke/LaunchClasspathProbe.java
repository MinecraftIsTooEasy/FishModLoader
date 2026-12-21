package smoke;

import java.io.File;
import java.io.IOException;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.jar.JarFile;
import java.util.zip.ZipFile;

/** Inspect the classes visible to this JVM, including multi-release JAR overrides. */
public final class LaunchClasspathProbe {
    public static void main(String[] args) throws IOException {
        if (args.length < 3) throw new IllegalArgumentException("Expected loader, named game and launch libraries");
        var owners = new HashMap<String, String>();
        var conflicts = new LinkedHashMap<String, Integer>();
        for (String path : args) {
            File file = new File(path);
            try (var jar = new JarFile(file, false, ZipFile.OPEN_READ, Runtime.version())) {
                var entries = jar.versionedStream().iterator();
                while (entries.hasNext()) {
                    String name = entries.next().getName();
                    if (!name.endsWith(".class") || name.startsWith("META-INF/") || name.equals("module-info.class")) continue;
                    String first = owners.putIfAbsent(name, file.getName());
                    if (first != null) conflicts.merge(first + " and " + file.getName(), 1, Integer::sum);
                }
            }
        }
        if (!conflicts.isEmpty()) {
            conflicts.forEach((pair, count) -> System.err.println(pair + " share " + count + " classes"));
            throw new IllegalStateException("Duplicate classes on the launch classpath");
        }
        System.out.println("Launch classpath passed with " + owners.size() + " classes in " + args.length + " JARs");
    }
}
