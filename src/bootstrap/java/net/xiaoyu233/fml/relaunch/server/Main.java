package net.xiaoyu233.fml.relaunch.server;

import net.xiaoyu233.fml.relaunch.JavaVersionCheck;

import java.lang.reflect.InvocationTargetException;

public class Main {
    public static void main(String[] args) throws Exception {
        JavaVersionCheck.check(true);
        System.setProperty("file.encoding", "UTF-8");
        try {
            Class<?> delegate = Class.forName("net.xiaoyu233.fml.relaunch.LaunchDelegate");
            delegate.getMethod("delegateLaunch", String.class, String[].class, boolean.class)
                    .invoke(null, "net.minecraft.server.MinecraftServer", args, true);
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
