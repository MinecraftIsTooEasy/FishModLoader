package probe;

import net.xiaoyu233.fml.FishLoader;
import net.xiaoyu233.fml.FishModLoader;
import net.xiaoyu233.fml.relaunch.Bootstrap;
import net.xiaoyu233.fml.relaunch.Launch;
import net.xiaoyu233.fml.relaunch.ModEntrypoints;

public final class Launcher {
    public static void main(String[] args) throws Exception {
        boolean server = args[0].equals("server");
        var loader = Launcher.class.getClassLoader();
        if (loader.getResource("org/lwjgl/opengl/Display.class") != null
                || loader.getResource("net/java/games/input/Controller.class") != null) {
            throw new AssertionError("Unexpected LWJGL 2 or JInput dependency");
        }
        if (args[0].equals("missingBridge")) {
            try {
                Bootstrap.launch(Target.class.getName(), args, false);
                throw new AssertionError("Started a client without the LWJGL 3 bridge");
            } catch (IllegalStateException expected) {
                if (!expected.getMessage().contains("fishloader:" + args[1] + ":lwjgl3")) throw expected;
                return;
            }
        }
        if (server) {
            if (loader.getResource("org/lwjglx/opengl/Display.class") != null
                    || loader.getResource("org/lwjgl/Version.class") != null) {
                throw new AssertionError("Client graphics on the server classpath");
            }
        } else {
            // Link the published bridge and SDL3 bindings without opening a native window.
            Class.forName("org.lwjglx.opengl.Display", false, loader).getDeclaredMethods();
            Class.forName("org.lwjgl.sdl.SDLInit", false, loader);
            var version = Class.forName("org.lwjglx.Sys").getMethod("getVersion").invoke(null);
            if (!version.toString().startsWith("3.")) throw new AssertionError("Unexpected LWJGL " + version);
            System.out.println("Published FishLoader bridge linked with LWJGL " + version);
        }
        Bootstrap.launch(Target.class.getName(), args, server);
        if (!args[0].equalsIgnoreCase((String) Launch.blackboard.get("example_mod.loaded"))) {
            throw new AssertionError("Example mod did not initialize on " + args[0]);
        }
        System.out.println("Example mod passed on " + args[0] + " with FishLoader " + args[1]);
    }

    public static final class Target {
        @SuppressWarnings("deprecation")
        public static void main(String[] args) {
            if (!FishLoader.VERSION.equals(args[1]) ||
                    FishModLoader.getModContainer("fishmodloader").orElseThrow()
                            != FishLoader.getModContainer("fishloader").orElseThrow()) {
                throw new AssertionError("Unexpected loader version or legacy alias");
            }
            if (FishLoader.isServer()) ModEntrypoints.initializeServer();
            else ModEntrypoints.initializeClient();
        }
    }
}
