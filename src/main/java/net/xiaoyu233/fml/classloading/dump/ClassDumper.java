package net.xiaoyu233.fml.classloading.dump;

import net.xiaoyu233.fml.FishLoader;
import net.xiaoyu233.fml.config.Configs;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.tree.ClassNode;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

public class ClassDumper {

    private static boolean shouldDump(String className, DumpStage stage) {
        return Configs.Debug.DEBUG.get() && stage.shouldDump()
                && className.startsWith(Configs.Debug.DumpClass.DUMP_PREFIX.get());
    }

    public static void dumpClassStaged(ClassNode classNode, String className, DumpStage stage) {
        if (!shouldDump(className, stage)) return;
        ClassWriter writer = new ClassWriter(0);
        classNode.accept(writer);
        writeClass(writer.toByteArray(), className, stage);
    }

    public static void dumpClassStaged(byte[] bytes, String className, DumpStage stage) {
        if (shouldDump(className, stage)) writeClass(bytes, className, stage);
    }

    private static void writeClass(byte[] bytes, String className, DumpStage stage) {
        className = className.replace(".","/");
        Path dumpPath = Configs.Debug.DumpClass.DUMP_PATH.get().toPath().resolve(stage.name().toLowerCase()).resolve(className + ".class");
        try {
            ensureDumpDir(dumpPath.getParent());
            Files.write(dumpPath, bytes, StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING);
        } catch (IOException e) {
            FishLoader.LOGGER.error("Cannot dump class {} to {}", className, dumpPath, e);
        }
    }

    private static void ensureDumpDir(Path path) throws IOException {
        if (Files.exists(path)) {
            return;
        }
        Files.createDirectories(path);
    }
}
