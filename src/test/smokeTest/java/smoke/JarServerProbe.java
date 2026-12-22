package smoke;

import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;
import net.xiaoyu233.fml.FishLoader;
import net.xiaoyu233.fml.relaunch.Launch;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Installed only in the standalone server probe JVM, which must stop before world creation. */
public final class JarServerProbe implements PreLaunchEntrypoint {
    @Override
    public void onPreLaunch() {
        String marker = System.getProperty("probe.server.marker");
        if (marker == null) throw new IllegalStateException("Only run this mod via smokeJarServer");
        ClassLoader bootstrap = FishLoader.class.getClassLoader();
        if (!FishLoader.isServer() || bootstrap.getParent() != ClassLoader.getPlatformClassLoader()
                || getClass().getClassLoader() != Launch.knotLoader.getClassLoader()
                || bootstrap == getClass().getClassLoader()
                || !FishLoader.hasMod("mite") || !FishLoader.hasMod("fishloader_server_probe")) {
            throw new AssertionError("Invalid standalone server bootstrap");
        }
        try {
            Files.writeString(Path.of(marker), FishLoader.getModsJson().toString());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        System.exit(0);
    }
}
