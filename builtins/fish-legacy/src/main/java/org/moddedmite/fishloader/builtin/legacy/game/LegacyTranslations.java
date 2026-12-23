package org.moddedmite.fishloader.builtin.legacy.game;

import net.xiaoyu233.fml.reload.event.LanguageResourceReloadEvent;
import org.moddedmite.fishloader.builtin.mite.api.LanguageReloadListener;

import java.util.Map;

public final class LegacyTranslations implements LanguageReloadListener {
    @Override
    public void reload(Map<String, String> translations, String language) {
        LanguageResourceReloadEvent.post(translations, language);
    }
}
