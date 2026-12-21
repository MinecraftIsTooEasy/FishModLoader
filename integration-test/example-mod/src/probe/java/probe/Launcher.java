package probe;

import net.xiaoyu233.fml.FishLoader;
import net.xiaoyu233.fml.FishModLoader;
import net.xiaoyu233.fml.relaunch.Bootstrap;
import net.xiaoyu233.fml.relaunch.Launch;
import net.xiaoyu233.fml.relaunch.ModEntrypoints;

public final class Launcher {
    public static void main(String[] args) throws Exception {
        Bootstrap.launch(Target.class.getName(), args, args[0].equals("server"));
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
