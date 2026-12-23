package net.xiaoyu233.fml;

import net.fabricmc.api.EnvType;
import net.fabricmc.loader.impl.discovery.ArgumentModCandidateFinder;
import net.fabricmc.loader.impl.discovery.ModCandidate;
import net.fabricmc.loader.impl.discovery.ModDiscoverer;
import net.fabricmc.loader.impl.discovery.ModResolutionException;
import net.fabricmc.loader.impl.metadata.DependencyOverrides;
import net.fabricmc.loader.impl.metadata.VersionOverrides;
import net.fabricmc.loader.impl.util.Arguments;
import net.fabricmc.loader.impl.util.SystemProperties;
import net.xiaoyu233.fml.classloading.KnotClassLoaderInterface;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;
import org.moddedmite.fishloader.testing.JarBuilder;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.moddedmite.fishloader.ModBuilder.mod;

/** Package-local loader access for the discovery suite. */
public final class DiscoveryProbe {
    public static final String FISH = "fish.mod.json";
    public static final String FML = "fml.mod.json";
    public static final String FABRIC = "fabric.mod.json";
    private static final Path GAME = Path.of(System.getProperty("minecraft.path"));
    private static final ConcurrentLinkedQueue<String> warnings = new ConcurrentLinkedQueue<>();

    private static final AbstractAppender appender = new AbstractAppender("warnings", null, null, false, Property.EMPTY_ARRAY) {
        @Override public void append(LogEvent event) {
            String text = event.getMessage().getFormattedMessage();
            if (event.getLevel() == Level.WARN && text.contains("Please migrate to fish.mod.json")) warnings.add(text);
        }
    };

    public static void startCapture() {
        appender.start();
        ((Logger) FishLoader.LOGGER).addAppender(appender);
    }

    public static void stopCapture() {
        ((Logger) FishLoader.LOGGER).removeAppender(appender);
        appender.stop();
    }

    private static ModDiscovery discovery(Path root, boolean dev, EnvType side) {
        return new ModDiscovery(root.resolve("config"), root.resolve("mods"), root.resolve(".fish/nestedMods"), dev, side);
    }

    private static List<ModCandidate> resolve(Path root, Path... dirs) throws ModResolutionException {
        var args = new Arguments();
        if (dirs.length > 0) args.put(Arguments.ADD_MODS, String.join(File.pathSeparator, Arrays.stream(dirs).map(Path::toString).toList()));
        warnings.clear();
        return discovery(root, false, EnvType.CLIENT).resolve(KnotClassLoaderInterface.create(), args, BuiltinMods.create(GAME));
    }

    public static void checkPriority(Path root) throws Exception {
        Path mods = Files.createDirectories(root.resolve("mods"));
        Path legacy = Files.createDirectories(root.resolve("legacy"));
        Path both = Files.createDirectories(root.resolve("both"));
        Files.write(legacy.resolve(FML), mod("legacy_dir").field("depends", Map.of("fishmodloader", ">=3")).json());
        Files.write(legacy.resolve(FABRIC), invalid());
        Files.write(both.resolve(FISH), mod("fish_dir").field("depends", Map.of("fishloader", ">=4")).json());
        Files.write(both.resolve(FML), invalid());
        Files.write(mods.resolve("compat.jar"), mod("fabric_jar").jar(FABRIC));
        Files.write(mods.resolve("primary.jar"), new JarBuilder().entry(FABRIC, invalid())
                .entry(FML, invalid()).entry(FISH, mod("fish_jar").json()).bytes());
        Files.write(mods.resolve("client.jar"), mod("client_only").field("environment", "client").jar(FISH));
        var modsById = new ModRegistry(resolve(root, legacy, both));
        for (String id : List.of("legacy_dir", "fish_dir", "fabric_jar", "fish_jar", "client_only")) {
            if (!modsById.contains(id)) throw new AssertionError("Missing " + id);
        }
        if (warnings.size() != 2 || !warned("legacy_dir", FML) || !warned("fabric_jar", FABRIC)) {
            throw new AssertionError("Wrong migration warnings " + warnings);
        }
        var server = discovery(root, false, EnvType.SERVER).resolve(KnotClassLoaderInterface.create(), new Arguments(), BuiltinMods.create(GAME));
        if (new ModRegistry(server).contains("client_only")) throw new AssertionError("Client mod on server");
    }

    public enum Source { DIRECTORY, JAR, CLASSPATH_GROUP, NESTED }

    public static void checkSelection(Path root, Source source, String winner, boolean broken) throws Exception {
        checkSelection(root, source, winner, broken, true);
    }

    public static void checkSelection(Path root, Source source, String winner, boolean broken, boolean legacy) throws Exception {
        // Put lower priorities first, including in the ZIP stream and the first classpath root.
        var entries = new LinkedHashMap<String, byte[]>();
        for (String name : List.of(FABRIC, FML, FISH)) {
            if (name.equals(winner)) {
                entries.put(name, broken ? invalid() : mod("selected").field("depends", Map.of("fishmodloader", ">=3")).json());
                break;
            }
            entries.put(name, mod("ignored_" + name.substring(0, name.indexOf('.'))).json());
        }

        boolean skipped = !legacy && !winner.equals(FISH);
        warnings.clear();
        List<ModCandidate> result;
        try {
            result = scan(root, source, entries);
        } catch (ModResolutionException e) {
            if (skipped || !broken || !warnings.isEmpty()) throw e;
            for (Throwable cause = e; cause != null; cause = cause.getCause()) {
                String message = String.valueOf(cause.getMessage());
                if (message.contains(root.toRealPath().toString()) && message.contains("!/" + winner)
                        && (source != Source.NESTED || message.contains("parent.jar -> child.jar"))) return;
            }
            throw e;
        }
        var selected = result.stream().filter(m -> !m.isBuiltin()).map(ModCandidate::getId).sorted().toList();
        if (skipped) {
            List<String> expected = source == Source.NESTED ? List.of("parent") : List.of();
            assertThat(selected).containsExactlyElementsOf(expected);
            assertThat(warnings).isEmpty();
            return;
        }
        if (broken) throw new AssertionError("Accepted malformed metadata at " + root);
        List<String> expected = source == Source.NESTED ? List.of("parent", "selected") : List.of("selected");
        assertThat(selected).as("selected mods in %s", root).containsExactlyElementsOf(expected);
        int expectedWarnings = winner.equals(FISH) ? 0 : 1;
        if (warnings.size() != expectedWarnings || (expectedWarnings == 1 && !warned("selected", winner))) {
            throw new AssertionError(root + " warnings " + warnings);
        }
    }

    private static List<ModCandidate> scan(Path root, Source source, LinkedHashMap<String, byte[]> entries)
            throws IOException, ModResolutionException {
        Path mods = Files.createDirectories(root.resolve("mods"));
        var jar = new JarBuilder();
        entries.forEach(jar::entry);
        switch (source) {
            case JAR -> Files.write(mods.resolve("sample.jar"), jar.bytes());
            case NESTED -> Files.write(mods.resolve("parent.jar"),
                    mod("parent").withChild(FISH, jar.bytes()));
            case DIRECTORY, CLASSPATH_GROUP -> {
                Path first = Files.createDirectories(root.resolve("a"));
                boolean group = source == Source.CLASSPATH_GROUP;
                Path last = group ? Files.createDirectories(root.resolve("b")) : first;
                for (var entry : entries.entrySet()) {
                    Path path = entry.getKey().equals(entries.lastEntry().getKey()) ? last : first;
                    Files.write(path.resolve(entry.getKey()), entry.getValue());
                }
                if (!group) {
                    Files.write(first.resolve("private.jar"), mod("private_child").jar(FISH));
                    return resolve(root, first);
                }
                return resolveGroup(root, first, last);
            }
        }
        return resolve(root);
    }

    private static List<ModCandidate> resolveGroup(Path root, Path first, Path second) throws ModResolutionException {
        var loader = KnotClassLoaderInterface.create();
        loader.addCodeSource(first);
        loader.addCodeSource(second);
        String previous = System.setProperty(SystemProperties.PATH_GROUPS, first + File.pathSeparator + second);
        try {
            return discovery(root, true, EnvType.CLIENT).resolve(loader, new Arguments(), BuiltinMods.create(GAME));
        } finally {
            if (previous == null) System.clearProperty(SystemProperties.PATH_GROUPS);
            else System.setProperty(SystemProperties.PATH_GROUPS, previous);
        }
    }

    public static void checkIsolation(Path root) throws Exception {
        Path mods = Files.createDirectories(root.resolve("mods"));
        Path legacy = Files.createDirectories(root.resolve("legacy"));
        Files.write(legacy.resolve(FML), mod("legacy_dir").json());
        Files.write(legacy.resolve("private.jar"), mod("private_child").jar(FISH));
        Files.write(mods.resolve("old.jar"), mod("old_parent").withChild(FABRIC, new JarBuilder().entry(FISH, invalid()).bytes()));
        Files.write(mods.resolve("other.jar"), mod("other").jar(FISH));
        System.setProperty(SystemProperties.DISABLE_MOD_IDS, " ,fish-legacy, other ,");
        var candidates = resolve(root, legacy);
        var disabled = new ModRegistry(candidates);
        if (candidates.stream().anyMatch(m -> !m.isBuiltin())
                || disabled.contains("fish-legacy") || !disabled.contains("fishmodloader") || !warnings.isEmpty()) {
            throw new AssertionError("Disabled mod leaked " + disabled.snapshot().keySet() + " " + warnings);
        }

        // The direct constructor must freeze the very same rules before any finder runs.
        var discoverer = new ModDiscoverer(new VersionOverrides(), new DependencyOverrides(root.resolve("config")),
                EnvType.CLIENT, false, BuiltinMods.create(GAME));
        var args = new Arguments();
        args.put(Arguments.ADD_MODS, legacy.toString());
        discoverer.addCandidateFinder(new ArgumentModCandidateFinder(false, args));
        System.clearProperty(SystemProperties.DISABLE_MOD_IDS);
        if (discoverer.discoverMods(new HashMap<>()).stream().anyMatch(m -> !m.isBuiltin())) {
            throw new AssertionError("Direct discoverer re-read the disabled list");
        }
        Files.write(mods.resolve("old.jar"), mod("old_parent").jar(FABRIC));
        var enabled = new ModRegistry(resolve(root, legacy));
        if (!enabled.contains("legacy_dir") || !enabled.contains("old_parent") || !enabled.contains("other")
                || enabled.contains("private_child") || enabled.contains("fish-legacy") || warnings.size() != 2) {
            throw new AssertionError("Stale discovery rules " + enabled.snapshot().keySet() + " " + warnings);
        }
    }

    public static void checkNested(Path root) throws Exception {
        Path mods = Files.createDirectories(root.resolve("mods"));
        Path parent = mods.resolve("parent.jar");
        byte[] leaf = new JarBuilder().entry(FABRIC, invalid()).entry(FML, mod("leaf").json()).bytes();
        byte[] inner = mod("inner").withChild(new JarBuilder().entry(FABRIC, invalid()).entry(FML, invalid()), FISH, leaf);
        Files.write(parent, mod("parent").withChild(FISH, inner));
        var selected = new ModRegistry(resolve(root));
        Path file = selected.snapshot().get("leaf").getCodeSourcePaths().getFirst();
        if (warnings.size() != 1 || !warned("leaf", FML)
                || !warnings.element().contains("parent.jar -> child.jar -> child.jar")
                || !file.startsWith(root.resolve(".fish/nestedMods"))
                || !Arrays.equals(Files.readAllBytes(file), leaf)) throw new AssertionError("Incorrect nested selection " + warnings);
        FileTime marker = FileTime.fromMillis(1000000000000L);
        Files.setLastModifiedTime(file, marker);
        resolve(root);
        if (!Files.getLastModifiedTime(file).equals(marker)) throw new AssertionError("Valid cache rewritten");
        Files.write(file, new byte[leaf.length]);
        resolve(root);
        if (!Arrays.equals(Files.readAllBytes(file), leaf)) throw new AssertionError("Corrupt cache reused");
        Files.write(parent, mod("parent").withChild(FISH, mod("replacement").jar(FABRIC)));
        var updated = new ModRegistry(resolve(root));
        if (updated.contains("inner") || updated.contains("leaf") || !updated.contains("replacement")
                || warnings.size() != 1 || !warned("replacement", FABRIC)) throw new AssertionError("Stale dependencies");
        Files.delete(parent);
        if (new ModRegistry(resolve(root)).contains("replacement")) throw new AssertionError("Orphan dependency");
    }

    public static void checkVariants(Path root) throws Exception {
        Path mods = Files.createDirectories(root.resolve("mods"));
        Path compat = Files.createDirectories(root.resolve("compat"));
        Files.write(compat.resolve(FABRIC), mod("fabric_dir").json());
        Files.write(mods.resolve("legacy.jar"), new JarBuilder().entry(FML, mod("legacy_jar").json()).entry(FABRIC, invalid()).bytes());
        Files.write(mods.resolve("old.jar"), mod("example").jar(FISH));
        Files.write(mods.resolve("new.jar"), mod("example").field("version", "2.0.0").jar(FISH));
        var selected = resolve(root, compat);
        var registry = new ModRegistry(selected);
        if (selected.stream().filter(m -> m.getId().equals("example")).count() != 1
                || !registry.find("example").orElseThrow().getMetadata().getVersion().getFriendlyString().equals("2.0.0")) {
            throw new AssertionError("Unexpected duplicate ID selection");
        }
        if (warnings.size() != 2 || !warned("legacy_jar", FML) || !warned("fabric_dir", FABRIC)) {
            throw new AssertionError("Incorrect fallback selection " + warnings);
        }
    }

    public static void checkFailures(Path root) throws Exception {
        Path file = Files.createDirectories(root.resolve("mods")).resolve("bad.jar");
        Files.write(file, mod("shadow").field("provides", List.of("fishmodloader")).jar(FISH));
        expectFailure(root, "fishmodloader");
        for (String id : List.of("fishloader", "fishmodloader")) {
            Files.write(file, mod(id).jar(FISH));
            expectFailure(root, id);
        }
        Files.write(file, mod("missing_dep").field("depends", Map.of("unavailable", "*")).jar(FISH));
        expectFailure(root, "unavailable");
        Files.write(file, mod("wrong_version").field("depends", Map.of("fishmodloader", ">=99")).jar(FISH));
        expectFailure(root, "fishmodloader");
    }

    public static void checkNestedConflict(Path root) throws Exception {
        Path file = Files.createDirectories(root.resolve("mods")).resolve("bad.jar");
        byte[] child = mod("nested").field("environment", "server").field("provides", List.of("fish-legacy")).jar(FISH);
        Files.write(file, mod("parent").withChild(FISH, child));
        expectFailure(root, "fish-legacy");
    }

    public static void checkMixinConflict(Path root) throws Exception {
        Path file = Files.createDirectories(root.resolve("mods")).resolve("duplicate.jar");
        Files.write(file, mod("other").field("mixins", List.of("fish.video.mixins.json")).jar(FISH));
        var registry = new ModRegistry(resolve(root));
        assertThatThrownBy(() -> MixinBootstrapper.initialize(registry.registrationOrder(), EnvType.CLIENT))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContainingAll("fish.video.mixins.json", "fish-video", "other");
    }

    private static void expectFailure(Path root, String expected) throws Exception {
        try {
            resolve(root);
            throw new AssertionError("Expected failure for " + expected);
        } catch (ModResolutionException e) {
            for (Throwable t = e; t != null; t = t.getCause()) {
                if (String.valueOf(t.getMessage()).contains(expected) && t.getMessage().contains("bad.jar")) return;
            }
            throw e;
        }
    }

    private static boolean warned(String id, String file) {
        String status = file.equals(FML) ? "deprecated" : "compatibility";
        return warnings.stream().anyMatch(w -> w.startsWith("Mod " + id + " at ")
                && w.endsWith(" uses " + status + " metadata " + file + ". Please migrate to fish.mod.json."));
    }

    private static byte[] invalid() { return "[]".getBytes(UTF_8); }
}
