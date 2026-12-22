package compat;

import org.lwjgl.BufferUtils;
import org.lwjgl.openal.AL;
import org.lwjgl.openal.AL11;
import org.lwjgl.openal.ALC10;

import java.util.function.BooleanSupplier;

import static org.lwjgl.openal.AL10.*;

/** Compiled against LWJGL 2 and executed with the SDL client libraries only. */
public final class LegacyAudio {
    public static void verify() throws Exception {
        BooleanSupplier created = AL::isCreated;
        AL.create(null, 44100, 60, false);
        var device = AL.getDevice();
        var context = AL.getContext();
        try {
            if (!created.getAsBoolean() || !device.isValid() || !context.isValid()
                    || ALC10.alcGetCurrentContext() != context || ALC10.alcGetContextsDevice(context) != device)
                throw new AssertionError("OpenAL handle mismatch");
            var rate = BufferUtils.createIntBuffer(1);
            ALC10.alcGetInteger(device, ALC10.ALC_FREQUENCY, rate);
            if (rate.get(0) <= 0 || ALC10.alcCloseDevice(device)) throw new AssertionError("Device state");

            int buffer = alGenBuffers();
            int source = alGenSources();
            try {
                alBufferData(buffer, AL_FORMAT_MONO16, BufferUtils.createShortBuffer(8000), 8000);
                if (AL11.alGetBufferi(buffer, AL_SIZE) != 16000) throw new AssertionError("PCM byte count");
                alSourcei(source, AL_BUFFER, buffer);
                alSourcei(source, AL_LOOPING, AL_TRUE);
                var position = BufferUtils.createFloatBuffer(3);
                position.put(0, 3f);
                alSource(source, AL_POSITION, position);
                position.put(0, 0f);
                alGetSource(source, AL_POSITION, position);
                if (position.get(0) != 3f) throw new AssertionError("Source position");
                var sources = BufferUtils.createIntBuffer(1).put(0, source);
                alSourcePlay(sources);
                expect(source, AL_PLAYING);
                alSourcePause(sources);
                expect(source, AL_PAUSED);
                alSourceRewind(sources);
                expect(source, AL_INITIAL);
                alSourcePlay(sources);
                alSourceStop(sources);
                expect(source, AL_STOPPED);
            } finally {
                alDeleteSources(source);
                alDeleteBuffers(buffer);
            }
        } finally {
            AL.destroy();
        }
        if (created.getAsBoolean() || device.isValid() || context.isValid()) throw new AssertionError("Leaked handles");
        try {
            ALC10.alcGetError(device);
            throw new AssertionError("Closed device accepted");
        } catch (IllegalStateException expected) {
            // The bridge must reject stale pointers before making a native call.
        }
        AL.create();
        AL.destroy();
        AL.destroy();
        System.out.println("Legacy OpenAL playback, pause, rewind, stop and device recreation passed");
    }

    private static void expect(int source, int state) {
        if (alGetSourcei(source, AL_SOURCE_STATE) != state || alGetError() != AL_NO_ERROR)
            throw new AssertionError("Expected OpenAL source state " + state);
    }
}
