package org.lwjglx.opengl;

public record PixelFormat(int depthBits) {
    public PixelFormat() { this(16); }
    public PixelFormat withDepthBits(int bits) { return new PixelFormat(bits); }
}
