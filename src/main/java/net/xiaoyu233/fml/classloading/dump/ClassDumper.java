package net.xiaoyu233.fml.classloading.dump;

import net.xiaoyu233.fml.config.LoaderConfig;
import org.moddedmite.fishloader.diagnostics.ClassDumpWriter;
import org.objectweb.asm.tree.ClassNode;

/** Preserve the original static entrypoints and bind the loader-owned configuration once. */
public class ClassDumper {
    private static final ClassDumpWriter WRITER =
            new ClassDumpWriter(LoaderConfig.DEBUG, LoaderConfig.DUMP_PREFIX, LoaderConfig.DUMP_PATH);

    public static void dumpClassStaged(ClassNode classNode, String className, DumpStage stage) {
        WRITER.dump(classNode, className, stage);
    }

    public static void dumpClassStaged(byte[] bytes, String className, DumpStage stage) {
        WRITER.dump(bytes, className, stage);
    }
}
