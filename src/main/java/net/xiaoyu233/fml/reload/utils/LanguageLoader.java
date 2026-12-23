package net.xiaoyu233.fml.reload.utils;

import com.google.gson.JsonParser;
import com.google.gson.Strictness;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import net.minecraft.Resource;
import net.minecraft.ResourceLocation;
import net.minecraft.ResourceManager;
import net.minecraft.ResourcePack;
import net.xiaoyu233.fml.FishLoader;
import net.xiaoyu233.fml.util.MITEReleaseAccess;

import java.io.BufferedReader;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

public final class LanguageLoader {
    private static final Pattern NUMBER_FORMAT = Pattern.compile("%(\\d+\\$)?[\\d.]*[df]");

    public interface PackSource {
        List<ResourcePack> fishloader$getPacks();
    }

    @FunctionalInterface
    public interface Listener {
        void reload(Map<String, String> translations, String language);
    }

    private LanguageLoader() {}

    public static void load(ResourceManager manager, List<String> languages, Map<String, String> translations) {
        translations.clear();
        List<ResourcePack> packs = manager instanceof PackSource source ? source.fishloader$getPacks() : List.of();
        String enhanced = null;
        for (String language : languages) {
            // MITE.lang loads last and ships an English-only name for this additional mode.
            if ("MITE".equals(language) && languages.contains("zh_CN") && MITEReleaseAccess.miteRelease == 196)
                enhanced = translations.get("performance.enhanced");
            // Some R196 installations omit the legacy language assets. Keep pack and mod overrides.
            if ("zh_CN".equals(language) && MITEReleaseAccess.miteRelease == 196) {
                var file = new ResourceLocation("fishloader", "video/zh_CN.lang", false);
                try (var input = LanguageLoader.class.getResourceAsStream("/net/xiaoyu233/fml/video/zh_CN.lang")) {
                    if (input != null) read(input, file, translations);
                } catch (IOException e) {
                    FishLoader.LOGGER.warn("Cannot load fallback video translations", e);
                }
            }
            FishLoader.invokeEntrypoints("languageReload", Listener.class, listener -> listener.reload(translations, language));
            if (packs.isEmpty()) {
                // Custom managers may only expose the combined resource view.
                loadCombined(manager, language, translations);
                continue;
            }
            // Language first, then pack priority, then file format within each pack.
            for (ResourcePack pack : packs) {
                for (String suffix : List.of(".lang", ".json")) {
                    for (Object domain : pack.getResourceDomains()) {
                        var file = new ResourceLocation((String) domain, "lang/" + language + suffix, false);
                        try {
                            if (pack.resourceExists(file)) read(pack.getInputStream(file), file, translations);
                        } catch (IOException | RuntimeException e) {
                            FishLoader.LOGGER.warn("Cannot load {} from {}: {}", file, pack.getPackName(), e.toString());
                        }
                    }
                }
            }
        }
        if (enhanced != null) translations.replace("performance.enhanced", "Enhanced", enhanced);
    }

    private static void loadCombined(ResourceManager manager, String language, Map<String, String> translations) {
        for (String suffix : List.of(".lang", ".json")) {
            for (Object domain : manager.getResourceDomains()) {
                var file = new ResourceLocation((String) domain, "lang/" + language + suffix, false);
                try {
                    for (Object resource : resources(manager, file)) {
                        try {
                            read(((Resource) resource).getInputStream(), file, translations);
                        } catch (IOException | RuntimeException e) {
                            FishLoader.LOGGER.warn("Cannot read {}: {}", file, e.toString());
                        }
                    }
                } catch (FileNotFoundException missing) {
                    // Each format and locale is optional.
                } catch (IOException | RuntimeException e) {
                    FishLoader.LOGGER.warn("Cannot load {}: {}", file, e.toString());
                }
            }
        }
    }

    // MITE strips the checked exception from the interface but still throws it for missing files.
    private static List<?> resources(ResourceManager manager, ResourceLocation file) throws IOException {
        return manager.getAllResources(file);
    }

    private static void read(InputStream input, ResourceLocation file, Map<String, String> translations) throws IOException {
        Map<String, String> entries = new HashMap<>();
        try (var reader = new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8))) {
            if (file.getResourcePath().endsWith(".json")) {
                JsonReader json = new JsonReader(reader);
                json.setStrictness(Strictness.STRICT);
                var object = JsonParser.parseReader(json).getAsJsonObject();
                if (json.peek() != JsonToken.END_DOCUMENT) throw new IOException("Trailing JSON data");
                for (var entry : object.entrySet()) {
                    if (!entry.getValue().isJsonPrimitive()) throw new IOException("Invalid translation " + entry.getKey());
                    entries.put(entry.getKey(), entry.getValue().getAsString());
                }
            } else {
                // Match MITE's first '=' split and numeric format conversion.
                for (String line; (line = reader.readLine()) != null;) {
                    int separator = line.indexOf('=');
                    if (separator < 0 || line.startsWith("#")) continue;
                    String value = NUMBER_FORMAT.matcher(line.substring(separator + 1)).replaceAll("%$1s");
                    entries.put(line.substring(0, separator), value);
                }
            }
        }
        translations.putAll(entries);
    }
}
