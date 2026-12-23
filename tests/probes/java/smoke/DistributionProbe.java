package smoke;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Set;
import java.util.jar.JarFile;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;

/** Check the actual upload against the raw, remapped and access-widened game. */
public final class DistributionProbe {
    private static final Pattern FORBIDDEN = Pattern.compile(
            "(^|/)(\\.\\.?|\\.git|\\.idea|\\.vscode|\\.gradle|\\.settings|\\.ds_store|smoketest|test-classes)(/|$)"
            + "|\\.(dll|dylib|jnilib|so(\\.\\d+)*|exe|iml|swp|tmp|bak|log)$|~$|^/|^[a-z]:");

    public static void main(String[] args) throws IOException, NoSuchAlgorithmException {
        if (args.length != 6) throw new IllegalArgumentException("Expected bundle, sources, workspace, raw, named and widened JARs");
        var sha256 = MessageDigest.getInstance("SHA-256");
        Set<String> gameFiles = new HashSet<>();
        for (int i = 3; i < args.length; i++) {
            try (var game = new JarFile(args[i])) {
                for (var entry : game.stream().toList()) {
                    if (entry.isDirectory() || entry.getSize() == 0 || entry.getName().startsWith("META-INF/")) continue;
                    gameFiles.add(HexFormat.of().formatHex(sha256.digest(read(game, entry))));
                }
            }
        }

        for (int i = 0; i < 2; i++) {
            checkArchive(args[i], args[2], i == 1, gameFiles, sha256);
        }
    }

    private static void checkArchive(String file, String workspace, boolean sources,
                                     Set<String> gameFiles, MessageDigest sha256) throws IOException {
        try (var bundle = new JarFile(file)) {
            if (!sources && (bundle.getJarEntry("net/xiaoyu233/fml/FishLoader.class") == null
                    || bundle.getJarEntry("META-INF/THIRD-PARTY.txt") == null)) {
                throw new IOException("Missing FishLoader or dependency notices in " + file);
            }
            Set<String> seen = new HashSet<>();
            for (var entry : bundle.stream().toList()) {
                if (entry.isDirectory()) continue;
                String name = entry.getName();
                String path = name.replace('\\', '/').toLowerCase(Locale.ROOT)
                        .replaceFirst("^meta-inf/versions/[0-9]+/", "");
                if (!seen.add(name) || FORBIDDEN.matcher(path).find()
                        || path.startsWith("net/minecraft/") || path.startsWith("assets/minecraft/")
                        || path.startsWith("smoke/") || path.startsWith("org/moddedmite/fishloader/smoke/")
                        || path.startsWith("org/moddedmite/fishloader/testing/") || path.startsWith("net/bytebuddy/")
                        || path.startsWith("org/moddedmite/fishloader/checker/")
                        || path.startsWith("org/moddedmite/fishloader/gradle/")
                        || path.equals("meta-inf/services/com.sun.source.util.plugin")
                        || path.startsWith("org/assertj/") || path.startsWith("org/junitpioneer/")
                        || path.startsWith("org/junit/") || path.startsWith("org/opentest4j/")
                        || path.startsWith("org/apiguardian/") || path.endsWith(".jar") || path.endsWith(".zip")
                        || (path.endsWith(".class") && !path.contains("/"))) {
                    throw new IOException("Unexpected distribution entry: " + name);
                }
                byte[] data = read(bundle, entry);
                String content = new String(data, StandardCharsets.UTF_8).replace('\\', '/');
                if (content.contains(workspace.replace('\\', '/')) || content.contains(System.getProperty("user.home").replace('\\', '/') + "/")) {
                    throw new IOException("Local path in distribution: " + name);
                }
                if (data.length >= 4 && data[0] == 'P' && data[1] == 'K' && data[2] == 3 && data[3] == 4) {
                    throw new IOException("Nested archive in distribution: " + name);
                }
                if (gameFiles.contains(HexFormat.of().formatHex(sha256.digest(data)))) {
                    throw new IOException("Game content in distribution: " + name);
                }
            }
        }
        System.out.println("Distribution check passed: " + file);
    }

    private static byte[] read(JarFile jar, ZipEntry entry) throws IOException {
        try (var stream = jar.getInputStream(entry)) {
            return stream.readAllBytes();
        }
    }
}
