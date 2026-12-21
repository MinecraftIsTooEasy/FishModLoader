package net.xiaoyu233.fml.relaunch.server;

import net.xiaoyu233.fml.relaunch.Bootstrap;

public class Main {
    public static void main(String[] args) throws Exception {
        Bootstrap.launch("net.minecraft.server.MinecraftServer", args, true);
    }
}
