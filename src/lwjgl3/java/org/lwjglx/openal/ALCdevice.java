package org.lwjglx.openal;

import org.lwjgl.openal.ALCCapabilities;

/** Legacy device identity. A closed native handle must never be reused. */
public final class ALCdevice {
    final long address;
    final ALCCapabilities capabilities;
    volatile boolean valid = true;

    ALCdevice(long address, ALCCapabilities capabilities) {
        this.address = address;
        this.capabilities = capabilities;
    }

    public boolean isValid() { return valid; }
}
