package net.xiaoyu233.fml.util;

import org.moddedmite.fishloader.diagnostics.LoaderLog;

public class Log {

    public static void info(String message){
        LoaderLog.LOGGER.info(message);
    }

    public static void info(String message, Object... args){
        LoaderLog.LOGGER.info(message, args);
    }

    public static void warn(String msg, Throwable t) {
        LoaderLog.LOGGER.warn(msg, t);
    }


    public static void warn(String msg, Object... args) {
        LoaderLog.LOGGER.warn(msg, args);
    }

    public static void debug(String s, Exception e) {
        LoaderLog.LOGGER.debug(s, e);
    }

    public static void warn(String msg) {
        LoaderLog.LOGGER.warn(msg);
    }
}
