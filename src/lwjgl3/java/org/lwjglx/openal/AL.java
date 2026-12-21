package org.lwjglx.openal;

import org.lwjgl.openal.ALC;
import org.lwjglx.LWJGLException;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;

import static org.lwjgl.openal.ALC10.*;

/** Paulscode creates a single process-wide context and uses it from its sound threads. */
public final class AL {
    private static long device, context;

    private AL() {}

    public static synchronized boolean isCreated() { return context != 0; }

    public static synchronized void create() throws LWJGLException {
        if (isCreated()) return;
        device = alcOpenDevice((ByteBuffer) null);
        if (device == 0) throw new LWJGLException("Could not open default OpenAL device");
        try {
            var caps = ALC.createCapabilities(device);
            context = alcCreateContext(device, (IntBuffer) null);
            if (context == 0 || !alcMakeContextCurrent(context)) {
                throw new LWJGLException("Could not activate OpenAL context");
            }
            org.lwjgl.openal.AL.createCapabilities(caps);
        } catch (Throwable failure) {
            destroy();
            throw failure;
        }
    }

    public static synchronized void destroy() {
        if (context != 0) {
            alcMakeContextCurrent(0);
            org.lwjgl.openal.AL.setCurrentProcess(null);
            alcDestroyContext(context);
            context = 0;
        }
        if (device != 0) {
            alcCloseDevice(device);
            device = 0;
        }
    }
}
