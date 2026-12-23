package org.moddedmite.fishloader.builtin.mite.api;

import java.util.Map;

@FunctionalInterface
public interface LanguageReloadListener {
    void reload(Map<String, String> translations, String language);
}
