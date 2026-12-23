package org.moddedmite.fishloader.diagnostics;

import net.xiaoyu233.fml.classloading.dump.DumpStage;
import net.xiaoyu233.fml.config.ConfigValue;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.tree.ClassNode;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Locale;

/** Retain live handles so a config reload affects subsequent classes. */
public record ClassDumpWriter(ConfigValue<Boolean> debug, ConfigValue<String> prefix, ConfigValue<File> directory) {
    private boolean enabled(String name, DumpStage stage) {
        return debug.get() && stage.shouldDump() && name.startsWith(prefix.get());
    }

    public void dump(ClassNode node, String name, DumpStage stage) {
        if (!enabled(name, stage)) return;
        var writer = new ClassWriter(0);
        node.accept(writer);
        write(writer.toByteArray(), name, stage);
    }

    public void dump(byte[] bytes, String name, DumpStage stage) {
        if (enabled(name, stage)) write(bytes, name, stage);
    }

    private void write(byte[] bytes, String name, DumpStage stage) {
        var path = directory.get().toPath().resolve(stage.name().toLowerCase(Locale.ROOT))
                .resolve(name.replace('.', '/') + ".class");
        try {
            Files.createDirectories(path.getParent());
            Files.write(path, bytes);
        } catch (IOException e) {
            LoaderLog.LOGGER.error("Cannot dump class {} to {}", name, path, e);
        }
    }
}
