package net.xiaoyu233.fml.relaunch;

import net.xiaoyu233.fml.classloading.KnotClassLoaderInterface;

public class LaunchClassBlocker {
    public static void blockClass(KnotClassLoaderInterface loader) {
        // Match whole packages so mods with names like net.xiaoyu233.fmladdon stay in Knot.
        loader.blockClassPrefix("net.xiaoyu233.fml.");
        loader.blockClassPrefix("org.moddedmite.fishloader.builtin.");
        loader.blockClassPrefix("org.apache.logging.");
        loader.blockClassPrefix("com.google.common.");
        loader.blockClassPrefix("org.spongepowered.asm.");
        loader.blockClassPrefix("org.objectweb.asm.");
        loader.blockClassPrefix("com.google.gson.");
        loader.blockClassPrefix("net.fabricmc.loader.");
        loader.blockClassPrefix("net.fabricmc.api.");
        loader.blockClassPrefix("com.chocohead.mm.");

        // These types reference transformed game classes and must share their loader.
        loader.whitelistClassPrefix("net.xiaoyu233.fml.video.VideoScreen");
        loader.whitelistClassPrefix("net.xiaoyu233.fml.reload.util.");
        loader.whitelistClassPrefix("net.xiaoyu233.fml.reload.utils.");
        // RIC supplies these legacy packages from its mod JAR.
        loader.whitelistClassPrefix("net.xiaoyu233.fml.reload.event.");
        loader.whitelistClassPrefix("net.xiaoyu233.fml.api.");
        loader.whitelistClassPrefix("net.xiaoyu233.fml.Translations");
        loader.whitelistClassPrefix("net.xiaoyu233.fml.util.Utils");
        loader.whitelistClassPrefix("net.xiaoyu233.fml.util.IdUtil");
        loader.whitelistClassPrefix("net.xiaoyu233.fml.reload.transform.StringTranslateAccessor");

        // Only accessor interfaces are loadable mixins. Static invokers need Knot's proxy transformation.
        for (String accessor : new String[]{"BlockAccessor", "CraftingManagerInvoker", "EntityHumanTrans",
                "EntityLivestockAccessor", "EnumCommandAccessor", "SkillAccessor", "WorldAccessor", "WorldServerAccessor"}) {
            loader.whitelistClassPrefix("net.xiaoyu233.fml.reload.transform.util." + accessor);
        }
        loader.whitelistClassPrefix("net.xiaoyu233.fml.reload.transform.fix.skin.ThreadDownloadImageDataAccessor");
    }
}
