package org.lwjglx.opengl;

import org.lwjgl.sdl.SDL_DisplayMode;

public record DisplayMode(int width, int height, int frequency) {
    public DisplayMode(int width, int height) { this(width, height, 0); }
    DisplayMode(SDL_DisplayMode mode) { this(mode.w(), mode.h(), Math.round(mode.refresh_rate())); }

    public int getWidth() { return width; }
    public int getHeight() { return height; }
    public int getFrequency() { return frequency; }
    public int getBitsPerPixel() { return 32; }
}
