package net.xiaoyu233.fml.relaunch.server;

import net.fabricmc.loader.impl.discovery.ModResolutionException;
import net.xiaoyu233.fml.util.UrlUtil;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.jar.JarFile;

public class JarMainLauncher {
    private static final String SERVER_CLASS = "net/minecraft/server/MinecraftServer.class";
    private static final String BUNDLED_SERVER = "MITE-HDS.jar";

    public static void launch(String[] args) throws IOException, ModResolutionException, ClassNotFoundException,
            InvocationTargetException, NoSuchMethodException, IllegalAccessException {
        Path loaderJar = UrlUtil.getCodeSource(JarMainLauncher.class).toRealPath();
        Path gameJar = findServerJar(Path.of("").toAbsolutePath()).toRealPath();
        System.setProperty("java.class.path", loaderJar + File.pathSeparator + gameJar);
        System.setProperty("minecraft.path", gameJar.toString());

        // The standalone server needs the game's bundled libraries in its bootstrap classpath.
        // Knot owns all transformation. Server threads still need this parent after main returns.
        URL[] sources = {loaderJar.toUri().toURL(), gameJar.toUri().toURL()};
        @SuppressWarnings("resource")
        var bootstrap = new URLClassLoader("FishLoader server", sources, ClassLoader.getPlatformClassLoader());
        bootstrap.loadClass(Main.class.getName()).getMethod("main", String[].class).invoke(null, (Object) args);
    }

    static Path findServerJar(Path directory) throws IOException {
        List<Path> matches = new ArrayList<>();
        try (var jars = Files.newDirectoryStream(directory, "*.jar")) {
            for (Path path : jars) {
                if (!Files.isRegularFile(path)) continue;
                try (JarFile jar = new JarFile(path.toFile())) {
                    if (jar.getJarEntry(SERVER_CLASS) != null) matches.add(path);
                }
            }
        }

        if (matches.size() > 1) {
            throw new IllegalStateException("Expected one MITE-HDS JAR in " + directory + ", found " + matches);
        }
        if (!matches.isEmpty()) return matches.getFirst();

        try (InputStream bundled = JarMainLauncher.class.getResourceAsStream("/" + BUNDLED_SERVER)) {
            if (bundled == null) throw new FileNotFoundException("No MITE-HDS JAR in " + directory + " or bundled with FishLoader");
            Path target = directory.resolve(BUNDLED_SERVER);
            Files.copy(bundled, target);
            return target;
        }
    }
}
