package org.moddedmite.fishloader.config;

import net.xiaoyu233.fml.config.ModConfig;
import net.xiaoyu233.fml.config.ValueCodec;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class ModConfigTest {
    @Test
    void registrationWorksWithoutLoader() throws IOException {
        var loader = ModConfig.class.getClassLoader();
        assertThrows(ClassNotFoundException.class, () -> loader.loadClass("net.xiaoyu233.fml.FishLoader"));
        assertNull(loader.getResource("META-INF/fishloader/builtins/index.json"));

        var callbacks = new AtomicInteger();
        var config = ModConfig.create("first.json", 1).onReload(callbacks::incrementAndGet);
        var count = config.define("count", 1, ValueCodec.INT);
        Files.createDirectories(config.path().getParent());
        Files.writeString(config.path(), "{\"count\":7}");
        assertTrue(config.register().successful());
        assertEquals(7, count.get());
        assertTrue(config.register().successful());
        assertEquals(2, callbacks.get());
        var initial = ConfigRegistries.snapshot();
        assertEquals(1, initial.size());
        assertThrows(UnsupportedOperationException.class, initial::clear);
        var conflict = ModConfig.create("nested/../first.json", 1);
        assertThrows(IllegalArgumentException.class, conflict::register);

        var nextCalls = new AtomicInteger();
        var next = ModConfig.create("next.json", 1).onReload(nextCalls::incrementAndGet);
        config.onReload(() -> {
            assertFalse(Thread.holdsLock(ConfigRegistries.class));
            next.register();
        });
        ConfigRegistries.reloadAll();
        assertEquals(1, nextCalls.get());
        assertEquals(1, initial.size());
        assertEquals(2, ConfigRegistries.snapshot().size());
    }

    @Test
    void failedLoadAndSavePreserveValues() throws IOException {
        var config = ModConfig.create("protected.json", 1);
        var limit = config.define("limit", 1, ValueCodec.INT);
        Files.createDirectories(config.path().getParent());
        Files.writeString(config.path(), "{\"limit\":9}");
        assertTrue(config.reload().successful());
        Files.writeString(config.path(), "{");
        assertFalse(config.reload().successful());
        assertEquals(9, limit.get());
        assertEquals("{", Files.readString(config.path()));

        String newer = "{\"config_version\":2,\"limit\":11,\"unknown\":true}";
        Files.writeString(config.path(), newer);
        assertThrows(IOException.class, () -> config.save(limit, 15));
        assertEquals(9, limit.get());
        assertEquals(newer, Files.readString(config.path()));
    }
}
