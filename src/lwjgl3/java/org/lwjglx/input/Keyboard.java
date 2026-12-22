package org.lwjglx.input;

import org.lwjgl.sdl.SDL_KeyboardEvent;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Locale;

import static org.lwjgl.sdl.SDLKeyboard.SDL_GetScancodeName;
import static org.lwjgl.sdl.SDLKeycode.*;
import static org.lwjgl.sdl.SDLScancode.*;

public final class Keyboard {
    // SDL scancodes follow USB HID order. MITE 196 saves LWJGL 2 key numbers in options.txt.
    private static final int[] codes = new int[SDL_SCANCODE_COUNT];
    private static final boolean[] pressed = new boolean[256];
    private static final ArrayDeque<Event> events = new ArrayDeque<>();
    private static Event current = new Event(0, false, '\0');
    private static boolean repeat, skipText;

    private record Event(int key, boolean down, char character) {}

    static {
        map(SDL_SCANCODE_A, 30,48,46,32,18,33,34,35,23,36,37,38,50,49,24,25,16,19,31,20,22,47,17,45,21,44);
        map(SDL_SCANCODE_1, 2,3,4,5,6,7,8,9,10,11);
        map(SDL_SCANCODE_RETURN, 28,1,14,15,57,12,13,26,27,43,43,39,40,41,51,52,53,58);
        map(SDL_SCANCODE_F1, 59,60,61,62,63,64,65,66,67,68,87,88);
        map(SDL_SCANCODE_PRINTSCREEN, 183,70,197,210,199,201,211,207,209,205,203,208,200);
        map(SDL_SCANCODE_NUMLOCKCLEAR, 69,181,55,74,78,156,79,80,81,75,76,77,71,72,73,82,83);
        map(SDL_SCANCODE_NONUSBACKSLASH, 86,221,222,141,100,101,102);
        map(SDL_SCANCODE_LCTRL, 29,42,56,219,157,54,184,220);
    }

    private Keyboard() {}

    private static void map(int first, int... values) {
        System.arraycopy(values, 0, codes, first, values.length);
    }

    public static String getKeyName(int key) {
        if (key == 0) return "NONE";
        for (int i = 1; i < codes.length; i++) {
            if (codes[i] == key) return SDL_GetScancodeName(i).toUpperCase(Locale.ROOT);
        }
        return "KEY" + key;
    }

    public static boolean isKeyDown(int key) { return key > 0 && key < pressed.length && pressed[key]; }
    public static void enableRepeatEvents(boolean enabled) { repeat = enabled; }
    public static int getEventKey() { return current.key; }
    public static boolean getEventKeyState() { return current.down; }
    public static char getEventCharacter() { return current.character; }

    public static boolean next() {
        if (events.isEmpty()) return false;
        current = events.removeFirst();
        return true;
    }

    public static void key(SDL_KeyboardEvent event) {
        int scan = event.scancode();
        int key = scan >= 0 && scan < codes.length ? codes[scan] : 0;
        skipText = (event.repeat() && !repeat);
        if (key == 0 || skipText) return;
        pressed[key] = event.down();
        char character = 0;
        if (event.down() && (event.mod() & (SDL_KMOD_CTRL | SDL_KMOD_GUI)) != 0
                && (event.mod() & SDL_KMOD_RALT) == 0 && event.key() >= 'a' && event.key() <= 'z') {
            character = (char) (event.key() & 31);
        }
        skipText = character != 0;
        add(new Event(key, event.down(), character));
    }

    public static void text(String text) {
        if (skipText) {
            skipText = false;
            return;
        }
        if (text.isEmpty()) return;
        // Attach typed text to its key press. IME commits may have no corresponding physical key.
        Event last = events.peekLast();
        int index = 0;
        if (last != null && last.down && last.character == 0 && text.length() == 1) {
            events.removeLast();
            add(new Event(last.key, true, text.charAt(index++)));
        }
        while (index < text.length()) add(new Event(0, true, text.charAt(index++)));
    }

    private static void add(Event event) {
        if (events.size() == 256) events.removeFirst();
        events.add(event);
    }

    public static void reset() {
        events.clear();
        Arrays.fill(pressed, false);
        skipText = false;
    }
}
