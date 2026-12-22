package org.lwjglx.openal;

import org.lwjgl.openal.ALC;

import java.nio.IntBuffer;
import java.util.HashMap;
import java.util.Map;

/** Serialize handle operations so a sound thread cannot query a released device. */
public final class ALC10 {
    private static final Map<Long, ALCcontext> contexts = new HashMap<>();

    private ALC10() {}

    private static long address(ALCdevice device) {
        if (device == null) return 0;
        if (!device.isValid()) throw new IllegalStateException("Closed OpenAL device");
        return device.address;
    }

    private static long address(ALCcontext context) {
        if (context == null) return 0;
        if (!context.isValid()) throw new IllegalStateException("Destroyed OpenAL context");
        return context.address;
    }

    public static synchronized ALCdevice alcOpenDevice(String name) {
        long handle = org.lwjgl.openal.ALC10.alcOpenDevice(name);
        if (handle == 0) return null;
        try {
            return new ALCdevice(handle, ALC.createCapabilities(handle));
        } catch (Throwable failure) {
            org.lwjgl.openal.ALC10.alcCloseDevice(handle);
            throw failure;
        }
    }

    public static synchronized boolean alcCloseDevice(ALCdevice device) {
        if (device == null || !device.valid || contexts.values().stream().anyMatch(c -> c.device == device)) return false;
        if (!org.lwjgl.openal.ALC10.alcCloseDevice(device.address)) return false;
        device.valid = false;
        return true;
    }

    public static synchronized ALCcontext alcCreateContext(ALCdevice device, IntBuffer attributes) {
        if (device == null) throw new IllegalArgumentException("Missing OpenAL device");
        long handle = org.lwjgl.openal.ALC10.alcCreateContext(address(device), attributes);
        if (handle == 0) return null;
        var context = new ALCcontext(handle, device);
        contexts.put(handle, context);
        return context;
    }

    public static synchronized int alcMakeContextCurrent(ALCcontext context) {
        if (!org.lwjgl.openal.ALC10.alcMakeContextCurrent(address(context))) return 0;
        if (context != null && context.capabilities == null) {
            context.capabilities = org.lwjgl.openal.AL.createCapabilities(context.device.capabilities);
        }
        org.lwjgl.openal.AL.setCurrentProcess(context == null ? null : context.capabilities);
        return 1;
    }

    public static synchronized ALCcontext alcGetCurrentContext() {
        return contexts.get(org.lwjgl.openal.ALC10.alcGetCurrentContext());
    }

    public static synchronized ALCdevice alcGetContextsDevice(ALCcontext context) {
        return context != null && context.isValid() ? context.device : null;
    }

    public static synchronized void alcDestroyContext(ALCcontext context) {
        if (context == null || !context.isValid()) return;
        if (context == alcGetCurrentContext() && alcMakeContextCurrent(null) == 0)
            throw new IllegalStateException("Cannot release current OpenAL context");
        org.lwjgl.openal.ALC10.alcDestroyContext(context.address);
        contexts.remove(context.address);
        context.valid = false;
    }

    public static synchronized void alcSuspendContext(ALCcontext context) {
        org.lwjgl.openal.ALC10.alcSuspendContext(address(context));
    }

    public static synchronized void alcProcessContext(ALCcontext context) {
        org.lwjgl.openal.ALC10.alcProcessContext(address(context));
    }

    public static synchronized String alcGetString(ALCdevice device, int token) {
        return org.lwjgl.openal.ALC10.alcGetString(address(device), token);
    }

    public static synchronized void alcGetInteger(ALCdevice device, int token, IntBuffer result) {
        org.lwjgl.openal.ALC10.alcGetIntegerv(address(device), token, result);
    }

    public static synchronized int alcGetError(ALCdevice device) {
        return org.lwjgl.openal.ALC10.alcGetError(address(device));
    }

    public static synchronized boolean alcIsExtensionPresent(ALCdevice device, String name) {
        return org.lwjgl.openal.ALC10.alcIsExtensionPresent(address(device), name);
    }

    public static synchronized int alcGetEnumValue(ALCdevice device, String name) {
        return org.lwjgl.openal.ALC10.alcGetEnumValue(address(device), name);
    }
}
