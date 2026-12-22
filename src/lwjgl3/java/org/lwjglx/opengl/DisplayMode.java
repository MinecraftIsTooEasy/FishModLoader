package org.lwjglx.opengl;

import org.lwjgl.sdl.SDL_DisplayMode;
import static org.lwjgl.sdl.SDLPixels.SDL_BITSPERPIXEL;

public record DisplayMode(int width, int height, int frequency, int bitsPerPixel, boolean fullscreenCapable) {
    public DisplayMode(int width, int height) { this(width, height, 0); }
    public DisplayMode(int width, int height, int frequency) { this(width, height, frequency, 0, false); }
    DisplayMode(SDL_DisplayMode mode) {
        this(mode.w(), mode.h(), Math.round(mode.refresh_rate()), SDL_BITSPERPIXEL(mode.format()), true);
    }

    public int getWidth() { return width; }
    public int getHeight() { return height; }
    public int getFrequency() { return frequency; }
    public int getBitsPerPixel() { return bitsPerPixel; }
    public boolean isFullscreenCapable() { return fullscreenCapable; }
    public String toString() { return width + " x " + height + " x " + bitsPerPixel + " @" + frequency + "Hz"; }
}
