package net.xiaoyu233.fml.classloading;

import com.chocohead.mm.AsmTransformer;
import net.fabricmc.accesswidener.AccessWidenerClassVisitor;
import net.xiaoyu233.fml.FishLoader;
import net.xiaoyu233.fml.classloading.dump.ClassDumper;
import net.xiaoyu233.fml.classloading.dump.DumpStage;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.tree.ClassNode;

import static org.objectweb.asm.Opcodes.ASM9;

public class FMLClassTransformer {

    public static byte[] transform(String name, byte[] bytes, AsmTransformer asmTransformer) {
        boolean isMinecraftClass = name.startsWith("net.minecraft.") || name.startsWith("com.mojang.blaze3d.") || name.indexOf('.') < 0;
        var classModifier = asmTransformer.getClassModifier(name);
        boolean applyAccessWidener = isMinecraftClass && FishLoader.getAccessWidener().getTargets().contains(name);

        if (!applyAccessWidener && classModifier.isEmpty()) {
            return bytes;
        }

        ClassReader classReader = new ClassReader(bytes);
        ClassWriter classWriter = new ClassWriter(classReader, 0);
        // Access wideners run first. Only ClassTinkerers needs a mutable tree.
        ClassNode node = classModifier.isPresent() ? new ClassNode() : null;
        ClassVisitor visitor = node != null ? node : classWriter;
        if (applyAccessWidener) {
            visitor = AccessWidenerClassVisitor.createClassVisitor(ASM9, visitor, FishLoader.getAccessWidener());
            FishLoader.LOGGER.debug("[AW] Widened class: {}", name);
        }
        classReader.accept(visitor, 0);
        if (node != null) {
            if (applyAccessWidener) ClassDumper.dumpClassStaged(node, name, DumpStage.ACCESS_WIDENER);
            classModifier.orElseThrow().accept(node);
            node.accept(classWriter);
        }

        byte[] result = classWriter.toByteArray();
        ClassDumper.dumpClassStaged(result, name, node == null ? DumpStage.ACCESS_WIDENER : DumpStage.CLASS_TINKER);
        return result;
    }
}
