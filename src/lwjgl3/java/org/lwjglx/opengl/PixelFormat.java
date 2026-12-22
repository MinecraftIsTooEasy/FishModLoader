package org.lwjglx.opengl;

/** Immutable framebuffer requests. SDL negotiates the actual format at window creation. */
public record PixelFormat(int bits, int alpha, int depthBits, int stencil, int samples, boolean stereo, boolean srgb) {
    public PixelFormat {
        if (bits < 0 || alpha < 0 || depthBits < 0 || stencil < 0 || samples < 0)
            throw new IllegalArgumentException("Negative framebuffer size");
    }

    public PixelFormat() { this(16); }
    public PixelFormat(int depth) { this(0, depth, 0); }
    public PixelFormat(int alpha, int depth, int stencil) { this(alpha, depth, stencil, 0); }
    public PixelFormat(int alpha, int depth, int stencil, int samples) { this(0, alpha, depth, stencil, samples); }
    public PixelFormat(int bits, int alpha, int depth, int stencil, int samples) {
        this(bits, alpha, depth, stencil, samples, false, false);
    }

    public int getBitsPerPixel() { return bits; }
    public int getAlphaBits() { return alpha; }
    public int getDepthBits() { return depthBits; }
    public int getStencilBits() { return stencil; }
    public int getSamples() { return samples; }
    public boolean isStereo() { return stereo; }
    public boolean isSRGB() { return srgb; }

    public PixelFormat withBitsPerPixel(int n) { return new PixelFormat(n, alpha, depthBits, stencil, samples, stereo, srgb); }
    public PixelFormat withAlphaBits(int n) { return new PixelFormat(bits, n, depthBits, stencil, samples, stereo, srgb); }
    public PixelFormat withDepthBits(int n) { return new PixelFormat(bits, alpha, n, stencil, samples, stereo, srgb); }
    public PixelFormat withStencilBits(int n) { return new PixelFormat(bits, alpha, depthBits, n, samples, stereo, srgb); }
    public PixelFormat withSamples(int n) { return new PixelFormat(bits, alpha, depthBits, stencil, n, stereo, srgb); }
    public PixelFormat withStereo(boolean flag) { return new PixelFormat(bits, alpha, depthBits, stencil, samples, flag, srgb); }
    public PixelFormat withSRGB(boolean flag) { return new PixelFormat(bits, alpha, depthBits, stencil, samples, stereo, flag); }
}
