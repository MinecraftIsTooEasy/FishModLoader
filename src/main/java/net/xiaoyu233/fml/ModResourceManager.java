package net.xiaoyu233.fml;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.loader.api.ModContainer;
import net.xiaoyu233.fml.util.Constants;

import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;

public class ModResourceManager {
    /** @deprecated Mod IDs are registered automatically. Use {@link #getNamespaces()} for lookup. */
    @Deprecated(since = "4.0.0")
    public static final Set<String> namespaces = new CopyOnWriteArraySet<>(List.of("minecraft", Constants.MOD_ID));
    // These used to be public mutable fields. All resource domains now support JSON.
    @Deprecated public static final Set<String> resourceDomains = namespaces;
    @Deprecated public static final Set<String> jsonNamespaces = namespaces;

    @Deprecated
    public static Set<String> getResourceDomains() {
        return namespaces;
    }

    private static List<ModContainer> sources = List.of();

    static void initialize(List<? extends ModContainer> mods) {
        sources = List.copyOf(mods.stream().filter(mod -> !mod.getMetadata().getType().equals("builtin")
                || mod.getMetadata().getId().equals(Constants.MOD_ID)).toList());
        for (var mod : sources) registerNamespace(mod.getMetadata().getId());
    }

    public static List<ModContainer> resourceSources() {
        return sources;
    }

    /**
     * @deprecated FishLoader automatically registers the mod ID from {@code fish.mod.json}.
     * Place resources under {@code assets/<modid>/}.
     */
    @Deprecated(since = "4.0.1")
    @Environment(EnvType.CLIENT)
    public static void addResourcePackDomain(String namespace) {
        registerNamespace(namespace);
    }

    private static void registerNamespace(String namespace) {
        if (namespace == null || namespace.isBlank() || namespace.equals(".") || namespace.equals("..")
                || namespace.contains("/") || namespace.contains("\\")) {
            throw new IllegalArgumentException("Invalid resource namespace " + namespace);
        }
        namespaces.add(namespace);
    }

    /** @deprecated All registered namespaces support JSON and legacy language files. */
    @Deprecated(since = "4.0.0")
    @Environment(EnvType.CLIENT)
    public static void ableToJsonLang(String namespace) {
        addResourcePackDomain(namespace);
    }

    public static Set<String> getNamespaces() {
        return namespaces;
    }

    /** @deprecated Use getNamespaces(). */
    @Deprecated(since = "4.0.0")
    public static Set<String> getJsonNamespaces() {
        return getNamespaces();
    }
}
