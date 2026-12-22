package smoke;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.minecraft.MinecraftProfileTexture;
import com.mojang.authlib.properties.Property;
import com.mojang.authlib.yggdrasil.YggdrasilAuthenticationService;

import java.io.File;
import java.io.IOException;
import java.net.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.UUID;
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
        checkAuthlib();
        System.out.println("Launch classpath passed with " + owners.size() + " classes in " + args.length + " JARs");
    }

    // Exercise Log4j caller lookup and Authlib's Commons Codec calls without fetching a skin.
    private static void checkAuthlib() {
        var profile = new GameProfile(new UUID(0, 1), "Player");
        String url = "https://textures.minecraft.net/texture/test";
        String json = """
                {"textures":{"SKIN":{"url":"%s"}}}
                """.formatted(url);
        String data = Base64.getEncoder().encodeToString(json.getBytes(StandardCharsets.UTF_8));
        profile.getProperties().put("textures", new Property("textures", data));
        var service = new YggdrasilAuthenticationService(Proxy.NO_PROXY, "test").createMinecraftSessionService();
        var skin = service.getTextures(profile, false).get(MinecraftProfileTexture.Type.SKIN);
        if (skin == null || !url.equals(skin.getUrl())) throw new AssertionError("Authlib texture decoding failed");
    }
}
