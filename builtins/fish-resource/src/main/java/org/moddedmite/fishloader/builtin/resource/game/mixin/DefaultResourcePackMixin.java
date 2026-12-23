package org.moddedmite.fishloader.builtin.resource.game.mixin;

import net.minecraft.DefaultResourcePack;
import net.minecraft.ResourceLocation;
import net.xiaoyu233.fml.ModResourceManager;
import org.moddedmite.fishloader.api.Loader;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;

@Mixin(DefaultResourcePack.class)
public abstract class DefaultResourcePackMixin {
    @Shadow @Final private Map<?, ?> mapResourceFiles;

    // Classpath lookups can return a mod's file a second time as a vanilla resource.
    @Unique
    private Path fishloader$gameFile(ResourceLocation location) {
        String domain = location.getResourceDomain();
        String path = location.getResourcePath();
        if (!domain.equals("minecraft")) return null;
        // MITE gets localized vanilla .lang files from the external asset directory.
        if (path.endsWith(".lang") && !path.contains("en_US")) return null;
        return Loader.getInstance().getModContainer("minecraft").orElseThrow().findPath("assets/minecraft/" + path).orElse(null);
    }

    @Overwrite
    private InputStream getResourceStream(ResourceLocation location) throws IOException {
        Path path = fishloader$gameFile(location);
        return path == null ? null : Files.newInputStream(path);
    }

    @Overwrite
    public boolean resourceExists(ResourceLocation location) {
        return mapResourceFiles.containsKey(location.toString()) || fishloader$gameFile(location) != null;
    }

    @Overwrite
    public Set<String> getResourceDomains() {
        return ModResourceManager.getNamespaces();
    }
}
