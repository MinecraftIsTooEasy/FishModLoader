import net.fabricmc.tinyremapper.NonClassCopyMode;
import net.fabricmc.tinyremapper.OutputConsumerPath;
import net.fabricmc.tinyremapper.TinyRemapper;
import net.fabricmc.tinyremapper.TinyUtils;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.Opcodes;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Set;
import java.util.jar.JarFile;

/** Verify a local game without loading its classes. Only the private build directory receives game data. */
public final class PrepareMinecraft {
    private static final Set<String> KNOWN_R196 = Set.of(
            "3769e9713343e307c61df5ea506f029815830a656f46afa27ead6b54d969f7aa", // named
            "f828bc4c353b147172fdfbe65930792cc30b18c15921e0217416a2c17bb394a3", // official
            "80b0ddaa73006dcac1e46543464a5bc547e43375ace6e925013f14c0cf9083f4"  // Loom merged
    );

    public static void main(String[] args) throws Exception {
        Path input = Path.of(args[0]);
        Path mappings = Path.of(args[1]);
        Path output = Path.of(args[2]);
        if (input.toAbsolutePath().normalize().equals(output.toAbsolutePath().normalize())) {
            throw new IOException("The generated game JAR cannot be its own input");
        }
        var hash = MessageDigest.getInstance("SHA-256");
        try (var stream = new DigestInputStream(Files.newInputStream(input), hash)) {
            stream.transferTo(OutputStream.nullOutputStream());
        }
        String digest = HexFormat.of().formatHex(hash.digest());
        if (args[3].equals("known") ? !KNOWN_R196.contains(digest) : !args[3].equalsIgnoreCase(digest)) {
            throw new IOException("Unexpected MITE SHA-256 " + digest + ". Check your source and the trusted -PmiteSha256 pin.");
        }

        boolean named = verify(input);
        System.out.printf("Verified Minecraft 1.6.4 MITE R196 (%s), SHA-256 %s%n", named ? "named" : "official", digest);
        Path staging = Files.createTempDirectory(Files.createDirectories(output.getParent()), "prepare-");
        Path jar = staging.resolve("named.jar");
        try {
            if (named) {
                Files.copy(input, jar);
            } else {
                remap(input, mappings, jar);
                if (!verify(jar)) throw new IOException("Mapping did not produce named game classes");
            }
            Files.move(jar, output, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(jar);
            Files.deleteIfExists(staging);
        }
    }

    private static boolean verify(Path path) throws IOException {
        try (var jar = new JarFile(path.toFile())) {
            boolean named = jar.getEntry("net/minecraft/Minecraft.class") != null;
            if (named == (jar.getEntry("atv.class") != null)
                    || jar.getEntry(named ? "net/minecraft/Block.class" : "aqz.class") == null
                    || jar.getEntry("net/minecraft/server/MinecraftServer.class") == null
                    || jar.getEntry("net/minecraft/client/main/Main.class") == null) {
                throw new IOException("Expected one complete official or named MITE client/server JAR");
            }
            var constants = new java.util.HashMap<String, Object>();
            try (var in = jar.getInputStream(jar.getEntry(named ? "net/minecraft/Minecraft.class" : "atv.class"))) {
                new ClassReader(in).accept(new ClassVisitor(Opcodes.ASM9) {
                    @Override
                    public FieldVisitor visitField(int access, String name, String desc, String signature, Object value) {
                        constants.put(name, value);
                        return null;
                    }
                }, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            }
            if (!"1.6.4".equals(constants.get("MC_version")) || !Integer.valueOf(196).equals(constants.get("MITE_release_number"))) {
                throw new IOException("Expected Minecraft 1.6.4 MITE R196");
            }
            return named;
        }
    }

    private static void remap(Path input, Path mappings, Path output) throws IOException {
        var remapper = TinyRemapper.newRemapper()
                .withMappings(TinyUtils.createTinyMappingProvider(mappings, "official", "named"))
                .ignoreConflicts(true).checkPackageAccess(true).build();
        try (var writer = new OutputConsumerPath.Builder(output).build()) {
            writer.addNonClassFiles(input, NonClassCopyMode.UNCHANGED, remapper);
            remapper.readInputs(input);
            remapper.apply(writer);
        } finally {
            remapper.finish();
        }
    }
}
