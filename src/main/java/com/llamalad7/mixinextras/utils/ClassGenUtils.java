package com.llamalad7.mixinextras.utils;

import net.xiaoyu233.fml.classloading.KnotClassDelegate;
import net.xiaoyu233.fml.relaunch.Launch;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.MixinEnvironment;

import java.lang.invoke.MethodHandles;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

public class ClassGenUtils {
    private static final Map<String, byte[]> DEFINITIONS = new HashMap<>();

    public static void defineClass(ClassNode node, MethodHandles.Lookup scope) {
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        node.accept(writer);
        byte[] bytes = writer.toByteArray();
        String name = node.name.replace('/', '.');
        try {
            // Generated reference implementations must share Knot's copy of the MixinExtras interfaces.
            var loader = (KnotClassDelegate.ClassLoaderAccess) Launch.knotLoader.getClassLoader();
            loader.defineClassFwd(name, bytes, 0, bytes.length, scope.lookupClass().getProtectionDomain().getCodeSource());
        } catch (Throwable e) {
            throw new RuntimeException(
                    String.format(
                            "Failed to define class %s from %s! Please report to LlamaLad7!",
                            node.name, scope
                    ), e
            );
        }
        DEFINITIONS.put(name, bytes);
        MixinInternals.registerClassInfo(node);
        MixinInternals.getExtensions().export(MixinEnvironment.getCurrentEnvironment(), node.name, false, node);
    }

    /**
     * Exposed for use in specific custom classloader setups. You probably don't need this.
     */
    public static Map<String, byte[]> getDefinitions() {
        return Collections.unmodifiableMap(DEFINITIONS);
    }
}
