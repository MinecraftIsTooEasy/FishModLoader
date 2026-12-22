package org.lwjglx;

import org.lwjgl.Version;
import org.lwjgl.sdl.SDLClipboard;
import org.lwjgl.sdl.SDLMisc;

public final class Sys {
    private Sys() {}

    public static void initialize() { org.lwjgl.system.Library.initialize(); }
    public static boolean is64Bit() { return org.lwjgl.system.Pointer.POINTER_SIZE == 8; }
    public static String getClipboard() { return getClipboardString(); }
    public static void alert(String title, String message) {
        org.lwjgl.sdl.SDLMessageBox.SDL_ShowSimpleMessageBox(
                org.lwjgl.sdl.SDLMessageBox.SDL_MESSAGEBOX_INFORMATION, title, message, 0);
    }

    public static long getTime() { return System.nanoTime() / 1_000_000; }
    public static long getTimerResolution() { return 1000; }
    public static String getVersion() { return Version.getVersion(); }
    public static boolean openURL(String url) { return SDLMisc.SDL_OpenURL(url); }

    public static String getClipboardString() {
        String text = SDLClipboard.SDL_GetClipboardText();
        return text == null ? "" : text;
    }

    public static void setClipboardString(String text) {
        if (text != null) SDLClipboard.SDL_SetClipboardText(text);
    }
}
