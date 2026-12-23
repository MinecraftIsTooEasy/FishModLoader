package compat;

import net.xiaoyu233.fml.classloading.Lwjgl3Transformer;

public final class BridgeCheck extends ClassLoader {
    public static void main(String[] args) throws Exception {
        if (getSystemResource("org/lwjgl/input/Keyboard.class") != null) throw new AssertionError("LWJGL 2 on runtime classpath");
        try (var in = getSystemResourceAsStream("compat/LegacyInput.class")) {
            byte[] result = Lwjgl3Transformer.transform(in.readAllBytes());
            new BridgeCheck().defineClass(null, result, 0, result.length).getMethod("verify").invoke(null);
        }
    }
}
