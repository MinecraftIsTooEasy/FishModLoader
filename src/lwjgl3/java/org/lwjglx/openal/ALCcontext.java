package org.lwjglx.openal;

import org.lwjgl.openal.ALCapabilities;

public final class ALCcontext {
    final long address;
    final ALCdevice device;
    ALCapabilities capabilities;
    volatile boolean valid = true;

    ALCcontext(long address, ALCdevice device) {
        this.address = address;
        this.device = device;
    }

    public boolean isValid() { return valid && device.isValid(); }
}
