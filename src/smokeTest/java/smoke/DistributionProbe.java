package smoke;

import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Set;
import java.util.jar.JarFile;
import java.util.zip.ZipEntry;

/** Check the actual upload against the raw, remapped and access-widened game. */
public final class DistributionProbe {
    public static void main(String[] args) throws IOException, NoSuchAlgorithmException {
        if (args.length != 4) throw new IllegalArgumentException("Expected bundle, raw, named and widened JARs");
        var sha256 = MessageDigest.getInstance("SHA-256");
        Set<String> gameFiles = new HashSet<>();
        for (int i = 1; i < args.length; i++) {
            try (var game = new JarFile(args[i])) {
                for (var entry : game.stream().toList()) {
                    if (entry.isDirectory() || entry.getSize() == 0 || entry.getName().startsWith("META-INF/")) continue;
                    gameFiles.add(HexFormat.of().formatHex(sha256.digest(read(game, entry))));
                }
            }
        }

        try (var bundle = new JarFile(args[0])) {
            if (bundle.getJarEntry("net/xiaoyu233/fml/FishLoader.class") == null) {
                throw new IOException("Missing FishLoader in " + args[0]);
            }
            Set<String> seen = new HashSet<>();
            for (var entry : bundle.stream().toList()) {
                if (entry.isDirectory()) continue;
                String name = entry.getName();
                String path = name.replace('\\', '/').toLowerCase(Locale.ROOT)
                        .replaceFirst("^meta-inf/versions/[0-9]+/", "");
                if (!seen.add(name) || path.startsWith("net/minecraft/") || path.startsWith("assets/minecraft/")
                        || path.startsWith("smoke/") || path.endsWith(".jar") || path.endsWith(".zip")
                        || (path.endsWith(".class") && !path.contains("/"))) {
                    throw new IOException("Unexpected distribution entry: " + name);
                }
                byte[] data = read(bundle, entry);
                if (data.length >= 4 && data[0] == 'P' && data[1] == 'K' && data[2] == 3 && data[3] == 4) {
                    throw new IOException("Nested archive in distribution: " + name);
                }
                if (gameFiles.contains(HexFormat.of().formatHex(sha256.digest(data)))) {
                    throw new IOException("Game content in distribution: " + name);
                }
            }
        }
        System.out.println("Distribution check passed: " + args[0]);
    }

    private static byte[] read(JarFile jar, ZipEntry entry) throws IOException {
        try (var stream = jar.getInputStream(entry)) {
            return stream.readAllBytes();
        }
    }
}
