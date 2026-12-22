package org.lwjglx.openal;

import org.lwjgl.openal.AL10;
import org.lwjgl.openal.AL11;
import org.lwjgl.system.MemoryStack;

import java.nio.FloatBuffer;

/** Signatures that changed parameter types or moved between OpenAL versions. */
public final class AudioCompat {
    private AudioCompat() {}

    public static boolean alIsExtensionPresent(String name) { return AL10.alIsExtensionPresent(name); }
    public static int alGetEnumValue(String name) { return AL10.alGetEnumValue(name); }
    public static float alGetBufferf(int buffer, int token) { return AL10.alGetBufferf(buffer, token); }
    public static int alGetBufferi(int buffer, int token) { return AL10.alGetBufferi(buffer, token); }

    // LWJGL 2 declared a FloatBuffer for an integer query. Preserve the raw integer bits.
    public static void alGetListeneri(int token, FloatBuffer result) {
        int count = token == AL10.AL_ORIENTATION ? 6 : token == AL10.AL_POSITION || token == AL10.AL_VELOCITY ? 3 : 1;
        if (result.remaining() < count) throw new java.nio.BufferOverflowException();
        try (var stack = MemoryStack.stackPush()) {
            var values = stack.callocInt(6);
            AL11.alGetListeneriv(token, values);
            for (int i = 0; i < count; i++) result.put(result.position() + i, Float.intBitsToFloat(values.get(i)));
        }
    }
}
