package net.xiaoyu233.fml.reload.utils;

import net.minecraft.MetadataSection;
import net.minecraft.MetadataSerializer;
import net.minecraft.ResourceLocation;
import net.minecraft.ResourcePack;
import net.xiaoyu233.fml.FishLoader;
import net.xiaoyu233.fml.ModResourceManager;
import net.xiaoyu233.fml.relaunch.StartupProfiler;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Register each source with the game's per-domain fallback manager once per reload. */
public final class ModResourcePack implements ResourcePack {
    private static volatile Map<String, List<ModResourcePack>> verificationIndex = Map.of();
    private final String name;
    private final Map<String, Path> domains = new LinkedHashMap<>();

    private ModResourcePack(String name, Path assets, Set<String> registered) {
        this.name = name;
        try (var children = Files.list(assets)) {
            children.filter(Files::isDirectory).sorted().forEach(path -> {
                String domain = path.getFileName().toString();
                if (registered.contains(domain)) domains.put(domain, path);
            });
        } catch (IOException | UncheckedIOException e) {
            FishLoader.LOGGER.warn("Cannot index assets for {} at {}", name, assets, e);
        }
    }

    public static List<ModResourcePack> discover() {
        var registered = Set.copyOf(ModResourceManager.getNamespaces());
        List<ModResourcePack> result = new ArrayList<>();
        for (var mod : ModResourceManager.resourceSources()) {
            // The first root on a grouped development classpath has lookup priority.
            for (Path root : mod.getRootPaths().reversed()) {
                Path assets = root.toAbsolutePath().normalize().resolve(ModResourceManager.assetDirectory(mod));
                if (!Files.isDirectory(assets)) continue;
                var pack = new ModResourcePack(mod.getMetadata().getId(), assets, registered);
                if (!pack.domains.isEmpty()) result.add(pack);
            }
        }
        Map<String, List<ModResourcePack>> index = new LinkedHashMap<>();
        for (var pack : result) {
            for (String domain : pack.domains.keySet()) {
                index.computeIfAbsent(domain, ignored -> new ArrayList<>()).add(pack);
            }
        }
        verificationIndex = Map.copyOf(index);
        return result;
    }

    public static void clearVerificationIndex() {
        verificationIndex = Map.of();
    }

    public static boolean contains(ResourceLocation location) {
        for (var pack : verificationIndex.getOrDefault(location.getResourceDomain(), List.of())) {
            if (pack.resourceExists(location)) return true;
        }
        return false;
    }

    private Path find(ResourceLocation location) {
        if (!StartupProfiler.active()) return lookup(location);
        long start = System.nanoTime();
        try {
            return lookup(location);
        } finally {
            StartupProfiler.resourceQuery(start);
        }
    }

    private Path lookup(ResourceLocation location) {
        Path root = domains.get(location.getResourceDomain());
        if (root == null) return null;
        Path path = root.resolve(location.getResourcePath()).normalize();
        return path.startsWith(root) && Files.isRegularFile(path) ? path : null;
    }

    @Override
    public boolean resourceExists(ResourceLocation location) { return find(location) != null; }

    @Override
    public InputStream getInputStream(ResourceLocation location) {
        Path path = find(location);
        if (path == null) throw new IllegalArgumentException("Missing resource " + location + " in " + name);
        try {
            // SimpleResource may leave its metadata stream unread for the resource lifetime.
            if (location.getResourcePath().endsWith(".mcmeta")) return new ByteArrayInputStream(Files.readAllBytes(path));
            return Files.newInputStream(path);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot open " + location + " in " + name, e);
        }
    }

    @Override
    public Set<String> getResourceDomains() { return Collections.unmodifiableSet(domains.keySet()); }
    @Override
    public String getPackName() { return name; }
    @Override
    public MetadataSection getPackMetadata(MetadataSerializer serializer, String section) { return null; }
    @Override
    public BufferedImage getPackImage() { return null; }
}
