package net.xiaoyu233.fml.util;

import net.xiaoyu233.fml.FishLoader;

public class Log {

    public static void info(String message){
        FishLoader.LOGGER.info(message);
    }

    public static void info(String message, Object... args){
        FishLoader.LOGGER.info(message, args);
    }

    public static void warn(String msg, Throwable t) {
        FishLoader.LOGGER.warn(msg, t);
    }


    public static void warn(String msg, Object... args) {
        FishLoader.LOGGER.warn(msg, args);
    }

    public static void debug(String s, Exception e) {
        FishLoader.LOGGER.debug(s, e);
    }

    public static void warn(String msg) {
        FishLoader.LOGGER.warn(msg);
    }
}
