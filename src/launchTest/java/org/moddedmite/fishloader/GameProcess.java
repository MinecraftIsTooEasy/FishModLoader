package org.moddedmite.fishloader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.fail;

/** Keep Gradle workers, JUnit and any previous Mixin state out of the game JVM. */
final class GameProcess {
    static final Path BUILD = Path.of(System.getProperty("probe.build"));
    static final Path GAME = Path.of(System.getProperty("probe.game"));
    static final Path FIXTURES = Path.of(System.getProperty("probe.fixtures"));
    static final Path CLASSES = Path.of(System.getProperty("probe.smokeClasses"));

    private GameProcess() {}

    static String classpath(String side) {
        return System.getProperty("probe." + side + "Classpath");
    }

    static String runUnpacked(Path dir, String side, Map<String, ?> properties, String main, String... args)
            throws IOException, InterruptedException {
        var options = new HashMap<String, Object>(properties);
        options.put("fishloader.builtinResources", System.getProperty("probe.resources"));
        // Parent-owned APIs such as FMLClientProtocol live in separate project outputs.
        options.put("fabric.systemLibraries", System.getProperty("probe.classes"));
        String cp = classpath(side).replace(System.getProperty("probe.loader"), System.getProperty("probe.unpacked"));
        return run(dir, cp, options, main, args);
    }

    static String run(Path dir, String classpath, Map<String, ?> properties, String main, String... args)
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
            return output;
        } finally {
            if (child.isAlive()) child.destroyForcibly().waitFor();
        }
    }
}
