package net.xiaoyu233.fml.reload.event;

import net.minecraft.ResourceLocation;
import net.minecraft.SoundManager;

public class SoundsRegisterEvent {
    private final SoundManager soundManager;
    private final SoundRegisterer registerer;

    @FunctionalInterface
    public interface SoundRegisterer {
        void register(String path);
    }

    public SoundsRegisterEvent(SoundRegisterer registerer) {
        this.registerer = registerer;
        this.soundManager = null;
    }

    public SoundsRegisterEvent(SoundManager soundManager) {
        this.registerer = null;
        this.soundManager = soundManager;
    }

    @Deprecated(since = "3.4.1")
    public void register(String path) {
        if (registerer != null) registerer.register(path);
        else registerSound(new ResourceLocation(path));
    }

    public void registerSound(ResourceLocation identifier) {
        registerSound(identifier, 1);
    }

    public void registerSound(ResourceLocation identifier, int variantCount) {
        String path = identifier.toString().replace('.', '/');
        for (int i = 0; i < Math.max(1, variantCount); i++) {
            String file = path + (variantCount > 1 ? Integer.toString(i + 1) : "") + ".ogg";
            if (registerer != null) registerer.register(file);
            else soundManager.addSound(file);
        }
    }

    public void registerStreaming(ResourceLocation identifier) {
        String path = identifier.toString();
        path = path.replace(".", "/");
        if (registerer != null) registerer.register(path + ".ogg");
        else soundManager.addStreaming(path + ".ogg");
    }

    /**
     * Needs verifying.
     */
    public void registerMusic(ResourceLocation identifier) {
        String path = identifier.toString();
        path = path.replace(".", "/");
        if (registerer != null) registerer.register(path + ".ogg");
        else soundManager.addMusic(path + ".ogg");
    }

}
