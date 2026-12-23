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

import java.io.ByteArrayOutputStream;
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
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static java.nio.charset.StandardCharsets.UTF_8;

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
        Files.write(legacy.resolve(FML), json("legacy_dir", ",\"depends\":{\"fishmodloader\":\">=3\"}"));
        Files.write(legacy.resolve(FABRIC), invalid());
        Files.write(both.resolve(FISH), json("fish_dir", ",\"depends\":{\"fishloader\":\">=4\"}"));
        Files.write(both.resolve(FML), invalid());
        Files.write(mods.resolve("compat.jar"), jar(FABRIC, json("fabric_jar", "")));
        Files.write(mods.resolve("primary.jar"), jar(FABRIC, invalid(), FML, invalid(), FISH, json("fish_jar", "")));
        Files.write(mods.resolve("client.jar"), jar(FISH, json("client_only", ",\"environment\":\"client\"")));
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
                entries.put(name, broken ? invalid() : json("selected", ",\"depends\":{\"fishmodloader\":\">=3\"}"));
                break;
            }
            entries.put(name, json("ignored_" + name.substring(0, name.indexOf('.')), ""));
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
            var expected = source == Source.NESTED ? List.of("parent") : List.of();
            if (!selected.equals(expected) || !warnings.isEmpty()) {
                throw new AssertionError("Disabled metadata leaked " + selected + " " + warnings);
            }
            return;
        }
        if (broken) throw new AssertionError("Accepted malformed metadata at " + root);
        var expected = source == Source.NESTED ? List.of("parent", "selected") : List.of("selected");
        if (!selected.equals(expected)) throw new AssertionError(root + " selected " + selected);
        int expectedWarnings = winner.equals(FISH) ? 0 : 1;
        if (warnings.size() != expectedWarnings || (expectedWarnings == 1 && !warned("selected", winner))) {
            throw new AssertionError(root + " warnings " + warnings);
        }
    }

    private static List<ModCandidate> scan(Path root, Source source, LinkedHashMap<String, byte[]> entries)
            throws IOException, ModResolutionException {
        Path mods = Files.createDirectories(root.resolve("mods"));
        switch (source) {
            case JAR -> Files.write(mods.resolve("sample.jar"), jar(entries));
            case NESTED -> Files.write(mods.resolve("parent.jar"),
                    jar(FISH, withChild("parent"), "child.jar", jar(entries)));
            case DIRECTORY, CLASSPATH_GROUP -> {
                Path first = Files.createDirectories(root.resolve("a"));
                boolean group = source == Source.CLASSPATH_GROUP;
                Path last = group ? Files.createDirectories(root.resolve("b")) : first;
                for (var entry : entries.entrySet()) {
                    Path path = entry.getKey().equals(entries.lastEntry().getKey()) ? last : first;
                    Files.write(path.resolve(entry.getKey()), entry.getValue());
                }
                if (!group) {
                    Files.write(first.resolve("private.jar"), jar(FISH, json("private_child", "")));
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
        Files.write(legacy.resolve(FML), json("legacy_dir", ""));
        Files.write(legacy.resolve("private.jar"), jar(FISH, json("private_child", "")));
        Files.write(mods.resolve("old.jar"), jar(FABRIC, withChild("old_parent"), "child.jar", jar(FISH, invalid())));
        Files.write(mods.resolve("other.jar"), jar(FISH, json("other", "")));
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
        Files.write(mods.resolve("old.jar"), jar(FABRIC, json("old_parent", "")));
        var enabled = new ModRegistry(resolve(root, legacy));
        if (!enabled.contains("legacy_dir") || !enabled.contains("old_parent") || !enabled.contains("other")
                || enabled.contains("private_child") || enabled.contains("fish-legacy") || warnings.size() != 2) {
            throw new AssertionError("Stale discovery rules " + enabled.snapshot().keySet() + " " + warnings);
        }
    }

    public static void checkNested(Path root) throws Exception {
        Path mods = Files.createDirectories(root.resolve("mods"));
        Path parent = mods.resolve("parent.jar");
        byte[] leaf = jar(FABRIC, invalid(), FML, json("leaf", ""));
        byte[] inner = jar(FABRIC, invalid(), FML, invalid(), FISH, withChild("inner"), "child.jar", leaf);
        Files.write(parent, jar(FISH, withChild("parent"), "child.jar", inner));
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
        Files.write(parent, jar(FISH, withChild("parent"), "child.jar", jar(FABRIC, json("replacement", ""))));
        var updated = new ModRegistry(resolve(root));
        if (updated.contains("inner") || updated.contains("leaf") || !updated.contains("replacement")
                || warnings.size() != 1 || !warned("replacement", FABRIC)) throw new AssertionError("Stale dependencies");
        Files.delete(parent);
        if (new ModRegistry(resolve(root)).contains("replacement")) throw new AssertionError("Orphan dependency");
    }

    public static void checkVariants(Path root) throws Exception {
        Path mods = Files.createDirectories(root.resolve("mods"));
        Path compat = Files.createDirectories(root.resolve("compat"));
        Files.write(compat.resolve(FABRIC), json("fabric_dir", ""));
        Files.write(mods.resolve("legacy.jar"), jar(FML, json("legacy_jar", ""), FABRIC, invalid()));
        Files.write(mods.resolve("old.jar"), jar(FISH, json("example", "")));
        String newer = new String(json("example", ""), UTF_8).replace("1.0.0", "2.0.0");
        Files.write(mods.resolve("new.jar"), jar(FISH, newer.getBytes(UTF_8)));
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
        Files.write(file, jar(FISH, json("shadow", ",\"provides\":[\"fishmodloader\"]")));
        expectFailure(root, "fishmodloader");
        for (String id : List.of("fishloader", "fishmodloader")) {
            Files.write(file, jar(FISH, json(id, "")));
            expectFailure(root, id);
        }
        Files.write(file, jar(FISH, json("missing_dep", ",\"depends\":{\"unavailable\":\"*\"}")));
        expectFailure(root, "unavailable");
        Files.write(file, jar(FISH, json("wrong_version", ",\"depends\":{\"fishmodloader\":\">=99\"}")));
        expectFailure(root, "fishmodloader");
    }

    public static void checkNestedConflict(Path root) throws Exception {
        Path file = Files.createDirectories(root.resolve("mods")).resolve("bad.jar");
        byte[] child = jar(FISH, json("nested", ",\"environment\":\"server\",\"provides\":[\"fish-legacy\"]"));
        Files.write(file, jar(FISH, withChild("parent"), "child.jar", child));
        expectFailure(root, "fish-legacy");
    }

    public static void checkMixinConflict(Path root) throws Exception {
        Path file = Files.createDirectories(root.resolve("mods")).resolve("duplicate.jar");
        Files.write(file, jar(FISH, json("other", ",\"mixins\":[\"fish.video.mixins.json\"]")));
        var registry = new ModRegistry(resolve(root));
        try {
            MixinBootstrapper.initialize(registry.registrationOrder(), EnvType.CLIENT);
            throw new AssertionError("Accepted conflicting Mixin configuration");
        } catch (IllegalArgumentException expected) {
            String message = expected.getMessage();
            if (!message.contains("fish.video.mixins.json") || !message.contains("fish-video") || !message.contains("other")) {
                throw expected;
            }
        }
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

    private static byte[] withChild(String id) {
        return json(id, ",\"jars\":[{\"file\":\"child.jar\"}]");
    }

    private static byte[] json(String id, String fields) {
        return ("{\"schemaVersion\":1,\"id\":\"" + id + "\",\"version\":\"1.0.0\"" + fields + "}").getBytes(UTF_8);
    }

    private static byte[] jar(Object... entries) throws IOException {
        var files = new LinkedHashMap<String, byte[]>();
        for (int i = 0; i < entries.length; i += 2) files.put((String) entries[i], (byte[]) entries[i + 1]);
        return jar(files);
    }

    private static byte[] jar(Map<String, byte[]> files) throws IOException {
        var out = new ByteArrayOutputStream();
        try (var jar = new JarOutputStream(out)) {
            for (var entry : files.entrySet()) {
                jar.putNextEntry(new JarEntry(entry.getKey()));
                jar.write(entry.getValue());
                jar.closeEntry();
            }
        }
        return out.toByteArray();
    }
}
