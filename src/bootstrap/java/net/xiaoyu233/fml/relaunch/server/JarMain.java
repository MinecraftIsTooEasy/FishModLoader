package net.xiaoyu233.fml.relaunch.server;

import net.xiaoyu233.fml.relaunch.JavaVersionCheck;

import java.lang.reflect.InvocationTargetException;

public class JarMain {
    public static void main(String[] args) throws Exception {
        JavaVersionCheck.check(true);
        try {
            Class<?> launcher = Class.forName("net.xiaoyu233.fml.relaunch.server.JarMainLauncher");
            launcher.getMethod("launch", String[].class).invoke(null, (Object) args);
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
