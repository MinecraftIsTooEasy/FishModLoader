package net.xiaoyu233.fml.relaunch;

import net.fabricmc.api.EnvType;
import net.fabricmc.loader.impl.discovery.ModResolutionException;
import net.xiaoyu233.fml.classloading.KnotClassLoaderInterface;
import net.xiaoyu233.fml.classloading.LibClassifier;
import net.xiaoyu233.fml.classloading.McLibrary;
import net.xiaoyu233.fml.util.LoaderUtil;
import net.xiaoyu233.fml.util.UrlConversionException;
import net.xiaoyu233.fml.util.UrlUtil;

import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;

public class LaunchDelegate {
    public static void delegateLaunch(String mainClass, String[] args, boolean server)
            throws ClassNotFoundException, NoSuchMethodException, IOException, ModResolutionException {
        StartupProfiler.begin();
        Path gameJar = findMinecraftPath(mainClass);
        KnotClassLoaderInterface loader = KnotClassLoaderInterface.create();
        addLaunchLibraries(loader, gameJar);
        LaunchClassBlocker.blockClass(loader);
        EnvType environment = server ? EnvType.SERVER : EnvType.CLIENT;
        loader.setValidParentClassPath(new LibClassifier<>(McLibrary.class, environment).getSystemLibraries());
        Launch.launch(loader, mainClass, args, server, gameJar);
    }

    private static void addLaunchLibraries(KnotClassLoaderInterface loader, Path gameJar) throws IOException {
        // Only the remapped game JAR belongs in Knot, even when the raw JAR has a symlink or relative path.
        for (String entry : System.getProperty("java.class.path").split(File.pathSeparator)) {
            if (entry.equals("*") || entry.endsWith(File.separator + "*")) continue;
            Path path = Path.of(entry);
            if (!Files.exists(path)) continue;
            Path realPath = path.toRealPath();
            if (!gameJar.equals(realPath)) loader.addCodeSource(realPath);
        }
    }

    private static Path findMinecraftPath(String mainClass) throws IOException {
        String property = System.getProperty("minecraft.path");
        if (property != null) return Path.of(property).toRealPath();

        // Locate the resource without defining an untransformed Minecraft class in the parent.
        String resource = LoaderUtil.getClassFileName(mainClass);
        URL url = LaunchDelegate.class.getClassLoader().getResource(resource);
        if (url == null) {
            throw new IOException("Cannot locate " + resource + " on the classpath. Set -Dminecraft.path to the game JAR.");
        }
        try {
            return UrlUtil.getCodeSource(url, resource).toRealPath();
        } catch (UrlConversionException e) {
            throw new IOException("Cannot locate the game JAR for " + url, e);
        }
    }
}
