package org.lwjglx;

import org.lwjgl.Version;
import org.lwjgl.sdl.SDLClipboard;
import org.lwjgl.sdl.SDLMisc;

public final class Sys {
    private Sys() {}

    public static long getTime() { return System.nanoTime() / 1_000_000; }
    public static long getTimerResolution() { return 1000; }
    public static String getVersion() { return Version.getVersion(); }
    public static boolean openURL(String url) { return SDLMisc.SDL_OpenURL(url); }

    public static String getClipboardString() {
        String text = SDLClipboard.SDL_GetClipboardText();
        return text == null ? "" : text;
    }

    public static void setClipboardString(String text) {
        if (text != null && !text.isEmpty()) SDLClipboard.SDL_SetClipboardText(text);
    }
}
