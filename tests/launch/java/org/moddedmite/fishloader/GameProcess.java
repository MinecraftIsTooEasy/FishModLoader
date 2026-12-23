package org.moddedmite.fishloader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** Keep Gradle workers, JUnit and any previous Mixin state out of the game JVM. */
final class GameProcess {
    record LaunchResult(Path log, String output) {
        void expect(String... messages) {
            for (var message : messages) assertTrue(output.contains(message), () -> "Missing " + message + " in " + log);
        }
    }

    private GameProcess() {}

    static String classpath(String side) {
        return System.getProperty("probe." + side + "Classpath");
    }

    static LaunchResult run(Path dir, String classpath, Map<String, ?> properties, String main, String... args)
            throws IOException, InterruptedException {
        Files.createDirectories(dir);
        Path log = dir.resolve("probe.log");
        var command = new ArrayList<String>();
        command.add(ProcessHandle.current().info().command().orElseThrow());
        command.add("-Djava.awt.headless=true");
        properties.forEach((key, value) -> command.add("-D" + key + "=" + value));
        command.addAll(List.of("-cp", classpath, main));
        command.addAll(List.of(args));
        var child = new ProcessBuilder(command).directory(dir.toFile())
                .redirectErrorStream(true).redirectOutput(log.toFile()).start();
        try {
            if (!child.waitFor(2, TimeUnit.MINUTES)) fail("Timed out launching " + main + ", see " + log);
            String output = Files.readString(log);
            System.out.print(output);
            assertEquals(0, child.exitValue(), () -> main + " failed, see " + log + "\n" + output);
            return new LaunchResult(log, output);
        } finally {
            if (child.isAlive()) child.destroyForcibly().waitFor();
        }
    }
}
