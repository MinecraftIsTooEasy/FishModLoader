package smoke;

import net.xiaoyu233.fml.FishLoader;
import net.xiaoyu233.fml.LifecyclePhase;
import net.xiaoyu233.fml.relaunch.Bootstrap;
import net.xiaoyu233.fml.relaunch.ModEntrypoints;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/** Time Bootstrap through the side entrypoint in a new JVM, excluding process creation and shutdown. */
public final class StartupBenchmark {
    public static void main(String[] args) throws Exception {
        if (args.length == 1) {
            long start = System.nanoTime();
            Bootstrap.launch("smoke.StartupBenchmark$Target", args, args[0].equals("server"));
            long elapsed = System.nanoTime() - start;
            if (FishLoader.getLifecyclePhase() != LifecyclePhase.INITIALIZED) throw new AssertionError("Incomplete startup");
            Files.writeString(Path.of("elapsed.ns"), Long.toString(elapsed));
            return;
        }

        int runs = Integer.parseInt(args[2]);
        if (runs < 1) throw new IllegalArgumentException("benchmarkRuns must be positive");
        Path session = Files.createTempDirectory(Path.of("."), "run-").toAbsolutePath().normalize();
        System.out.println("Startup samples in " + session);
        for (String side : List.of("client", "server")) {
            long[] cold = new long[runs];
            long[] warm = new long[runs];
            for (int i = 0; i < runs; i++) {
                Path dir = Files.createDirectory(session.resolve(side + "-" + i));
                cold[i] = measure(dir, side, args, false);
                warm[i] = measure(dir, side, args, true);
            }
            System.out.printf(Locale.ROOT, "%s median (%d pairs): cold %.1f ms, warm %.1f ms%n",
                    side, runs, median(cold), median(warm));
        }
    }

    private static double median(long[] times) {
        Arrays.sort(times);
        return (times[(times.length - 1) / 2] + times[times.length / 2]) / 2_000_000.0;
    }

    private static long measure(Path dir, String side, String[] args, boolean warm) throws Exception {
        String kind = warm ? "warm" : "cold";
        Path log = dir.resolve(kind + ".log");
        Path marker = dir.resolve("elapsed.ns");
        Files.deleteIfExists(marker);
        boolean profile = Boolean.getBoolean("fishloader.profileStartup");
        var child = new ProcessBuilder(ProcessHandle.current().info().command().orElseThrow(),
                "-Dfishloader.profileStartup=" + profile, "-Djava.awt.headless=true", "-Dminecraft.path=" + args[0], "-Dfabric.addMods=" + args[1],
                "-cp", System.getProperty(side.equals("server") ? "probe.serverClasspath" : "java.class.path"),
                StartupBenchmark.class.getName(), side)
                .directory(dir.toFile()).redirectErrorStream(true).redirectOutput(log.toFile()).start();
        if (!child.waitFor(2, TimeUnit.MINUTES)) {
            child.destroyForcibly();
            throw new IOException("Startup timed out, see " + log);
        }
        String output = Files.readString(log);
        if (child.exitValue() != 0 || !Files.isRegularFile(marker)
                || output.contains("Startup profile ") != profile
                || (profile && (!output.contains("Startup profile INITIALIZED")
                    || !output.contains("mappingCache=" + (warm ? "hit" : "miss"))
                    || !output.contains("entrypoint " + side + "/fishloader_lifecycle_probe=")
                    || !output.contains("Knot classes=")))
                || !output.contains(warm ? "Found mapped jar cache" : "Remapping ")) {
            throw new IOException("Invalid " + kind + " launch, see " + log);
        }
        long nanos = Long.parseLong(Files.readString(marker));
        Files.move(marker, dir.resolve(kind + ".ns"));
        System.out.printf(Locale.ROOT, "%s %s %.1f ms%n", side, kind, nanos / 1_000_000.0);
        return nanos;
    }

    public static final class Target {
        public static void main(String[] args) {
            if (args[0].equals("server")) ModEntrypoints.initializeServer();
            else ModEntrypoints.initializeClient();
        }
    }
}
