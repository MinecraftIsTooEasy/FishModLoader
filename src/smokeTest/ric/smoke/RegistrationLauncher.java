package smoke;

import net.xiaoyu233.fml.FishLoader;
import net.xiaoyu233.fml.LifecyclePhase;
import net.xiaoyu233.fml.relaunch.Bootstrap;

public final class RegistrationLauncher {
    public static void main(String[] args) throws Exception {
        if (FishLoader.getLifecyclePhase() != LifecyclePhase.NEW) throw new AssertionError("Dirty lifecycle");
        Bootstrap.launch("smoke.RegistrationSmoke$Target", args, true);
        if (FishLoader.getLifecyclePhase() != LifecyclePhase.FAILED) throw new AssertionError("Missing failure");
        System.out.println("Registration probe passed");
    }
}
