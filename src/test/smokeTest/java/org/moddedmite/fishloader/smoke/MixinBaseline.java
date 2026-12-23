package org.moddedmite.fishloader.smoke;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.TreeSet;

/** Recorded from the packaged loader before extracting any built-ins. */
public record MixinBaseline(String scope, String mixin, String target, boolean accessor) {
    public static final List<String> ROOTS = List.of("net.xiaoyu233.fml", "org.moddedmite.fishloader");

    public static List<MixinBaseline> read() {
        var rows = new ArrayList<MixinBaseline>();
        try (var in = Objects.requireNonNull(MixinBaseline.class.getResourceAsStream("mixins.tsv"))) {
            for (String line : new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().skip(1).toList()) {
                String[] fields = line.split("\t");
                if (fields.length != 4 || !List.of("applied", "accessor").contains(fields[3])) {
                    throw new AssertionError("Invalid Mixin baseline row " + line);
                }
                rows.add(new MixinBaseline(fields[0], fields[1], fields[2], fields[3].equals("accessor")));
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        if (rows.isEmpty()) throw new AssertionError("Empty Mixin baseline");
        return List.copyOf(rows);
    }

    public boolean active(String side, boolean video, boolean terrain, boolean configUi) {
        return switch (scope) {
            case "common" -> true;
            case "client", "resource" -> side.equals("client");
            case "server" -> side.equals("server");
            case "config-ui" -> side.equals("client") && configUi;
            case "video" -> side.equals("client") && video;
            case "terrain" -> side.equals("client") && terrain;
            default -> throw new AssertionError("Unknown Mixin scope " + scope);
        };
    }

    public static void check(String source, List<String> expected, List<String> actual) {
        var missing = new TreeSet<>(expected);
        var extra = new TreeSet<>(actual);
        if (missing.size() != expected.size() || extra.size() != actual.size()) {
            throw new AssertionError(source + " contains duplicate Mixin entries");
        }
        missing.removeAll(actual);
        extra.removeAll(expected);
        if (!missing.isEmpty() || !extra.isEmpty()) {
            throw new AssertionError(source + " Mixin baseline mismatch, missing=" + missing
                    + ", unexpected=" + extra + ", expected=" + expected.size() + ", actual=" + actual.size());
        }
    }
}
