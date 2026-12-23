package net.xiaoyu233.fml.reload.event;

import net.xiaoyu233.fml.Translations;

import java.util.Map;
import java.util.Objects;

/** Extensible like the 3.x event, with the component accessors and value semantics of 4.x. */
public class LanguageResourceReloadEvent {
   private final Map translation;
   private final String languageKey;

   public LanguageResourceReloadEvent(Map translation, String languageKey) {
      this.translation = translation;
      this.languageKey = languageKey;
   }

   public Map getTranslation() {
      return this.translation;
   }

   public String getLanguageKey() {
      return this.languageKey;
   }

   public Map translation() {
      return translation;
   }

   public String languageKey() {
      return languageKey;
   }

   public static void post(Map<String, String> translations, String language) {
      MITEEvents.MITE_EVENT_BUS.post(new LanguageResourceReloadEvent(translations, language));
      Translations.addTranslationsFor(translations, language);
   }

   @Override
   public boolean equals(Object other) {
      return other instanceof LanguageResourceReloadEvent event && getClass() == event.getClass()
              && Objects.equals(translation, event.translation)
              && Objects.equals(languageKey, event.languageKey);
   }

   @Override
   public int hashCode() {
      return 31 * Objects.hashCode(translation) + Objects.hashCode(languageKey);
   }

   @Override
   public String toString() {
      return "LanguageResourceReloadEvent[translation=" + translation + ", languageKey=" + languageKey + "]";
   }
}
