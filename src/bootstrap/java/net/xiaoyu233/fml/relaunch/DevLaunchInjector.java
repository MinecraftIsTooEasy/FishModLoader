package net.xiaoyu233.fml.relaunch;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/** The manifest entry point must itself be loadable before checking the JVM version. */
public final class DevLaunchInjector {
    public DevLaunchInjector() {}

    public static void main(String[] args) throws Throwable {
        JavaVersionCheck.check(!"client".equals(System.getProperty("fml.dli.env")));
        MethodHandle launch = MethodHandles.publicLookup().findStatic(
                Class.forName("net.xiaoyu233.fml.relaunch.DevLaunch"), "main",
                MethodType.methodType(void.class, String[].class));
        launch.invokeExact(args);
    }
}
