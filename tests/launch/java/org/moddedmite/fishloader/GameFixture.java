package org.moddedmite.fishloader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

final class GameFixture {
    static final Path BUILD = Path.of(System.getProperty("probe.build"));
    static final Path GAME = Path.of(System.getProperty("probe.game"));
    static final Path FIXTURES = Path.of(System.getProperty("probe.fixtures"));
    static final Path CLASSES = Path.of(System.getProperty("probe.smokeClasses"));

    private GameFixture() {}

    static Path lifecycleMod(Path dir, boolean enabled) throws IOException {
        Path external = Files.createDirectories(dir.resolve("external"));
        Path fixture = FIXTURES.resolve("lifecycle");
        Files.createDirectories(external.resolve("smoke"));
        Files.copy(Path.of(System.getProperty("probe.apiClasses"), "smoke/ApiProbe.class"),
                external.resolve("smoke/ApiProbe.class"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        for (String file : new String[]{"smoke.accesswidener", "smoke.mixins.json", "fish.mod.json"}) {
            String content = Files.readString(fixture.resolve(file));
            if (file.equals("fish.mod.json")) {
                content = content.replace("\"main\": [", "\"main\": [\"smoke.ApiProbe\", ");
            }
            if (enabled && file.equals("fish.mod.json")) {
                content = content.replace("\"depends\": {", "\"depends\": {\"fish-probe\": \">=4\",");
            }
            Files.writeString(external.resolve(file), content);
        }
        return external;
    }
}
