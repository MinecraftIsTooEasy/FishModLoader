package net.xiaoyu233.fml;

import net.fabricmc.api.EnvType;
import net.fabricmc.loader.impl.discovery.ModCandidate;
import net.fabricmc.loader.impl.discovery.ModResolutionException;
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
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static java.nio.charset.StandardCharsets.UTF_8;

public final class DiscoveryProbe {
    private static final String FISH = "fish.mod.json";
    private static final String FML = "fml.mod.json";
    private static final String FABRIC = "fabric.mod.json";
    private static final Path GAME = Path.of(System.getProperty("minecraft.path"));
    private static final ConcurrentLinkedQueue<String> warnings = new ConcurrentLinkedQueue<>();

    public static void main(String[] args) throws Exception {
        var appender = new AbstractAppender("warnings", null, null, false, Property.EMPTY_ARRAY) {
            @Override public void append(LogEvent event) {
                String text = event.getMessage().getFormattedMessage();
                if (event.getLevel() == Level.WARN && text.contains("Please migrate to fish.mod.json")) warnings.add(text);
            }
        };
        appender.start();
        ((Logger) FishLoader.LOGGER).addAppender(appender);
        Path root = Files.createTempDirectory(Path.of("."), "fixtures-");
        checkPriority(root.resolve("priority"));
        checkClasspath(root.resolve("classpath"));
        checkNested(root.resolve("nested"));
        checkVariants(root.resolve("variants"));
        checkFailures(root.resolve("invalid"));
        System.out.println("Mod discovery checks passed");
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

    private static void checkPriority(Path root) throws Exception {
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

    private static void checkClasspath(Path root) throws Exception {
        Path first = Files.createDirectories(root.resolve("a"));
        Path second = Files.createDirectories(root.resolve("b"));
        Files.write(first.resolve(FML), invalid());
        Files.write(second.resolve(FISH), json("grouped", ""));
        var loader = KnotClassLoaderInterface.create();
        loader.addCodeSource(first);
        loader.addCodeSource(second);
        System.setProperty(SystemProperties.PATH_GROUPS, first + File.pathSeparator + second);
        try {
            warnings.clear();
            var selected = discovery(root, true, EnvType.CLIENT).resolve(loader, new Arguments(), BuiltinMods.create(GAME));
            if (!new ModRegistry(selected).contains("grouped") || !warnings.isEmpty()) throw new AssertionError("Grouped metadata");
        } finally {
            System.clearProperty(SystemProperties.PATH_GROUPS);
        }
    }

    private static void checkNested(Path root) throws Exception {
        Path mods = Files.createDirectories(root.resolve("mods"));
        Path parent = mods.resolve("parent.jar");
        byte[] leaf = jar(FABRIC, invalid(), FML, json("leaf", ""));
        byte[] inner = jar(FABRIC, invalid(), FML, invalid(), FISH, withChild("inner"), "child.jar", leaf);
        Files.write(parent, jar(FISH, withChild("parent"), "child.jar", inner));
        var selected = new ModRegistry(resolve(root));
        Path file = selected.snapshot().get("leaf").getCodeSourcePaths().getFirst();
        if (warnings.size() != 1 || !warned("leaf", FML) || !file.startsWith(root.resolve(".fish/nestedMods"))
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

    private static void checkVariants(Path root) throws Exception {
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

    private static void checkFailures(Path root) throws Exception {
        Path file = Files.createDirectories(root.resolve("mods")).resolve("bad.jar");
        Files.write(file, jar(FML, json("fallback", ""), FISH, invalid()));
        expectFailure(root, FISH);
        Files.write(file, jar(FISH, withChild("parent"), "child.jar", jar(FABRIC, json("fallback", ""), FML, invalid())));
        expectFailure(root, FML);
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
        return warnings.stream().anyMatch(w -> w.contains("Mod " + id + " ") && w.contains(file));
    }

    private static byte[] invalid() { return "[]".getBytes(UTF_8); }

    private static byte[] withChild(String id) {
        return json(id, ",\"jars\":[{\"file\":\"child.jar\"}]");
    }

    private static byte[] json(String id, String fields) {
        return ("{\"schemaVersion\":1,\"id\":\"" + id + "\",\"version\":\"1.0.0\"" + fields + "}").getBytes(UTF_8);
    }

    private static byte[] jar(Object... entries) throws IOException {
        var out = new ByteArrayOutputStream();
        try (var jar = new JarOutputStream(out)) {
            for (int i = 0; i < entries.length; i += 2) {
                jar.putNextEntry(new JarEntry((String) entries[i]));
                jar.write((byte[]) entries[i + 1]);
                jar.closeEntry();
            }
        }
        return out.toByteArray();
    }
}
