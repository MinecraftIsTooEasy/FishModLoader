package org.lwjglx.openal;

import org.lwjgl.system.MemoryStack;
import org.lwjglx.LWJGLException;

import static org.lwjgl.openal.ALC10.*;
import static org.lwjglx.openal.ALC10.*;

/** Paulscode creates a single process-wide context and uses it from its sound threads. */
public final class AL {
    private static ALCdevice device;
    private static ALCcontext context;
    private static boolean initialized;

    private AL() {}

    public static synchronized boolean isCreated() { return initialized && (context == null || context.isValid()); }
    public static synchronized ALCdevice getDevice() { return device; }
    public static synchronized ALCcontext getContext() { return context; }

    public static void create() throws LWJGLException { create(null, -1, 0, false); }

    public static void create(String name, int frequency, int refresh, boolean sync) throws LWJGLException {
        create(name, frequency, refresh, sync, true);
    }

    public static synchronized void create(String name, int frequency, int refresh, boolean sync, boolean openDevice)
            throws LWJGLException {
        if (isCreated()) return;
        if (context != null) destroy();
        if (!openDevice) {
            org.lwjgl.openal.ALC.getFunctionProvider();
            initialized = true;
            return;
        }
        device = ALC10.alcOpenDevice(name);
        if (device == null) throw new LWJGLException("Could not open OpenAL device: " + name);
        try (var stack = MemoryStack.stackPush()) {
            var attributes = frequency == -1 ? null : stack.ints(ALC_FREQUENCY, frequency,
                    ALC_REFRESH, refresh, ALC_SYNC, sync ? ALC_TRUE : ALC_FALSE, 0);
            context = alcCreateContext(device, attributes);
            if (context == null || alcMakeContextCurrent(context) == 0)
                throw new LWJGLException("Could not activate OpenAL context");
            initialized = true;
        } catch (Throwable failure) {
            destroy();
            throw failure;
        }
    }

    public static synchronized void destroy() {
        if (context != null) alcDestroyContext(context);
        context = null;
        if (device != null && device.isValid() && !alcCloseDevice(device))
            throw new IllegalStateException("OpenAL device still in use");
        device = null;
        initialized = false;
    }
}
