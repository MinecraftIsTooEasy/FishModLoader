package org.lwjglx.input;

import org.lwjgl.sdl.SDL_KeyboardEvent;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Locale;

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

    // LWJGL 2.9.3 key names are part of saved mod configurations, independent of SDL layout.
    public static final int KEYBOARD_SIZE = 256;
    public static final int KEY_NONE = 0;
    public static final int KEY_ESCAPE = 1;
    public static final int KEY_1 = 2;
    public static final int KEY_2 = 3;
    public static final int KEY_3 = 4;
    public static final int KEY_4 = 5;
    public static final int KEY_5 = 6;
    public static final int KEY_6 = 7;
    public static final int KEY_7 = 8;
    public static final int KEY_8 = 9;
    public static final int KEY_9 = 10;
    public static final int KEY_0 = 11;
    public static final int KEY_MINUS = 12;
    public static final int KEY_EQUALS = 13;
    public static final int KEY_BACK = 14;
    public static final int KEY_TAB = 15;
    public static final int KEY_Q = 16;
    public static final int KEY_W = 17;
    public static final int KEY_E = 18;
    public static final int KEY_R = 19;
    public static final int KEY_T = 20;
    public static final int KEY_Y = 21;
    public static final int KEY_U = 22;
    public static final int KEY_I = 23;
    public static final int KEY_O = 24;
    public static final int KEY_P = 25;
    public static final int KEY_LBRACKET = 26;
    public static final int KEY_RBRACKET = 27;
    public static final int KEY_RETURN = 28;
    public static final int KEY_LCONTROL = 29;
    public static final int KEY_A = 30;
    public static final int KEY_S = 31;
    public static final int KEY_D = 32;
    public static final int KEY_F = 33;
    public static final int KEY_G = 34;
    public static final int KEY_H = 35;
    public static final int KEY_J = 36;
    public static final int KEY_K = 37;
    public static final int KEY_L = 38;
    public static final int KEY_SEMICOLON = 39;
    public static final int KEY_APOSTROPHE = 40;
    public static final int KEY_GRAVE = 41;
    public static final int KEY_LSHIFT = 42;
    public static final int KEY_BACKSLASH = 43;
    public static final int KEY_Z = 44;
    public static final int KEY_X = 45;
    public static final int KEY_C = 46;
    public static final int KEY_V = 47;
    public static final int KEY_B = 48;
    public static final int KEY_N = 49;
    public static final int KEY_M = 50;
    public static final int KEY_COMMA = 51;
    public static final int KEY_PERIOD = 52;
    public static final int KEY_SLASH = 53;
    public static final int KEY_RSHIFT = 54;
    public static final int KEY_MULTIPLY = 55;
    public static final int KEY_LMENU = 56;
    public static final int KEY_SPACE = 57;
    public static final int KEY_CAPITAL = 58;
    public static final int KEY_F1 = 59;
    public static final int KEY_F2 = 60;
    public static final int KEY_F3 = 61;
    public static final int KEY_F4 = 62;
    public static final int KEY_F5 = 63;
    public static final int KEY_F6 = 64;
    public static final int KEY_F7 = 65;
    public static final int KEY_F8 = 66;
    public static final int KEY_F9 = 67;
    public static final int KEY_F10 = 68;
    public static final int KEY_NUMLOCK = 69;
    public static final int KEY_SCROLL = 70;
    public static final int KEY_NUMPAD7 = 71;
    public static final int KEY_NUMPAD8 = 72;
    public static final int KEY_NUMPAD9 = 73;
    public static final int KEY_SUBTRACT = 74;
    public static final int KEY_NUMPAD4 = 75;
    public static final int KEY_NUMPAD5 = 76;
    public static final int KEY_NUMPAD6 = 77;
    public static final int KEY_ADD = 78;
    public static final int KEY_NUMPAD1 = 79;
    public static final int KEY_NUMPAD2 = 80;
    public static final int KEY_NUMPAD3 = 81;
    public static final int KEY_NUMPAD0 = 82;
    public static final int KEY_DECIMAL = 83;
    public static final int KEY_F11 = 87;
    public static final int KEY_F12 = 88;
    public static final int KEY_F13 = 100;
    public static final int KEY_F14 = 101;
    public static final int KEY_F15 = 102;
    public static final int KEY_F16 = 103;
    public static final int KEY_F17 = 104;
    public static final int KEY_F18 = 105;
    public static final int KEY_KANA = 112;
    public static final int KEY_F19 = 113;
    public static final int KEY_CONVERT = 121;
    public static final int KEY_NOCONVERT = 123;
    public static final int KEY_YEN = 125;
    public static final int KEY_NUMPADEQUALS = 141;
    public static final int KEY_CIRCUMFLEX = 144;
    public static final int KEY_AT = 145;
    public static final int KEY_COLON = 146;
    public static final int KEY_UNDERLINE = 147;
    public static final int KEY_KANJI = 148;
    public static final int KEY_STOP = 149;
    public static final int KEY_AX = 150;
    public static final int KEY_UNLABELED = 151;
    public static final int KEY_NUMPADENTER = 156;
    public static final int KEY_RCONTROL = 157;
    public static final int KEY_SECTION = 167;
    public static final int KEY_NUMPADCOMMA = 179;
    public static final int KEY_DIVIDE = 181;
    public static final int KEY_SYSRQ = 183;
    public static final int KEY_RMENU = 184;
    public static final int KEY_FUNCTION = 196;
    public static final int KEY_PAUSE = 197;
    public static final int KEY_HOME = 199;
    public static final int KEY_UP = 200;
    public static final int KEY_PRIOR = 201;
    public static final int KEY_LEFT = 203;
    public static final int KEY_RIGHT = 205;
    public static final int KEY_END = 207;
    public static final int KEY_DOWN = 208;
    public static final int KEY_NEXT = 209;
    public static final int KEY_INSERT = 210;
    public static final int KEY_DELETE = 211;
    public static final int KEY_CLEAR = 218;
    public static final int KEY_LMETA = 219;
    public static final int KEY_LWIN = 219;
    public static final int KEY_RMETA = 220;
    public static final int KEY_RWIN = 220;
    public static final int KEY_APPS = 221;
    public static final int KEY_POWER = 222;
    public static final int KEY_SLEEP = 223;

    private static final String[] names = new String[KEYBOARD_SIZE];
    private static final java.util.Map<String, Integer> indices = new java.util.HashMap<>();

    static {
        try {
            for (var field : Keyboard.class.getFields()) {
                String name = field.getName();
                if (!name.startsWith("KEY_") || name.endsWith("WIN")) continue;
                int key = field.getInt(null);
                names[key] = name.substring(4);
                indices.put(names[key], key);
            }
        } catch (IllegalAccessException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    public static String getKeyName(int key) {
        return key >= 0 && key < names.length ? names[key] : null;
    }

    public static int getKeyIndex(String name) {
        return name == null ? KEY_NONE : indices.getOrDefault(name.toUpperCase(Locale.ROOT), KEY_NONE);
    }

    public static int getKeyCount() { return indices.size(); }
    public static boolean areRepeatEventsEnabled() { return repeat; }
    public static int getNumKeyboardEvents() { return events.size(); }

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
