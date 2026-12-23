package org.moddedmite.fishloader.builtin;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.spongepowered.asm.mixin.Mixin;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class MixinOwnershipTest {
    @Mixin(Object.class)
    static class Fixture {}

    @Test
    void requiresOneDeclarationInTheOwningProject(@TempDir Path dir) throws IOException {
        Path classes = Files.createDirectory(dir.resolve("classes"));
        String name = Fixture.class.getName();
        try (var in = Fixture.class.getResourceAsStream("/" + name.replace('.', '/') + ".class")) {
            Files.copy(in, classes.resolve("Fixture.class"));
        }
        String config = "fixture.mixins.json";
        Files.writeString(dir.resolve(config), """
                {"package":"org.moddedmite.fishloader.builtin","client":["MixinOwnershipTest$Fixture"]}
                """);
        var ownership = new MixinOwnership();
        ownership.verify("fixture", classes, dir, List.of(config));
        var duplicate = assertThrows(IOException.class, () -> ownership.verify("another", classes, dir, List.of(config)));
        assertTrue(duplicate.getMessage().contains("Duplicate Mixin " + name));
        var missing = assertThrows(IOException.class, () -> new MixinOwnership().verify("fixture", classes, dir, List.of()));
        assertTrue(missing.getMessage().contains("undeclared Mixins") && missing.getMessage().contains(name));
        var foreign = assertThrows(IOException.class, () -> new MixinOwnership().verify("another", dir.resolve("empty"), dir, List.of(config)));
        assertTrue(foreign.getMessage().contains("no @Mixin " + name));
    }
}
