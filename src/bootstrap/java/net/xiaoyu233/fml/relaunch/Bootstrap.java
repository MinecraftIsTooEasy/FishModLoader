package net.xiaoyu233.fml.relaunch;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

/** Keep Java 25 launcher classes out of the bootstrap class signatures on older VMs. */
public final class Bootstrap {
    private Bootstrap() {
    }

    public static void launch(String mainClass, String[] args, boolean server) throws Exception {
        JavaVersionCheck.check(server);
        System.setProperty("file.encoding", "UTF-8");
        Method delegate = Class.forName("net.xiaoyu233.fml.relaunch.LaunchDelegate")
                .getMethod("delegateLaunch", String.class, String[].class, boolean.class);
        invoke(delegate, mainClass, args, server);
    }

    public static void launchServerJar(String[] args) throws Exception {
        JavaVersionCheck.check(true);
        Method launcher = Class.forName("net.xiaoyu233.fml.relaunch.server.JarMainLauncher")
                .getMethod("launch", String[].class);
        invoke(launcher, (Object) args);
    }

    private static void invoke(Method method, Object... args) throws Exception {
        try {
            method.invoke(null, args);
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause();
            if (cause instanceof Error) {
                throw (Error) cause;
            }
            if (cause instanceof Exception) {
                throw (Exception) cause;
            }
            throw e;
        }
    }
}
