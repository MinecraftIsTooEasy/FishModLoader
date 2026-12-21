package org.lwjglx.input;

import org.lwjgl.sdl.SDL_Event;
import org.lwjglx.opengl.Display;

import java.util.ArrayDeque;
import java.util.Arrays;

import static org.lwjgl.sdl.SDLEvents.*;
import static org.lwjgl.sdl.SDLMouse.*;

public final class Mouse {
    private record Event(int x, int y, int button, boolean down, int wheel) {}

    private static final ArrayDeque<Event> events = new ArrayDeque<>();
    private static final boolean[] pressed = new boolean[16];
    private static Event current = new Event(0, 0, -1, false, 0);
    private static int x, y;
    private static float dx, dy, wheel;

    private Mouse() {}

    public static int getX() { return x; }
    public static int getY() { return y; }
    public static int getDX() { int delta = (int) dx; dx -= delta; return delta; }
    public static int getDY() { int delta = (int) dy; dy -= delta; return delta; }
    public static int getEventX() { return current.x; }
    public static int getEventY() { return current.y; }
    public static int getEventDWheel() { return current.wheel; }
    public static int getEventButton() { return current.button; }
    public static boolean getEventButtonState() { return current.down; }
    public static boolean isButtonDown(int button) {
        return button >= 0 && button < pressed.length && pressed[button];
    }

    public static boolean next() {
        if (events.isEmpty()) return false;
        current = events.removeFirst();
        return true;
    }

    public static void setGrabbed(boolean grabbed) {
        Display.grabMouse(grabbed);
        dx = dy = 0;
    }

    public static void setCursorPosition(int newX, int newY) {
        Display.warpMouse(newX, newY);
        x = newX;
        y = newY;
    }

    public static void accept(SDL_Event event, float scaleX, float scaleY) {
        int button = -1, scroll = 0;
        boolean down = false;
        switch (event.type()) {
            case SDL_EVENT_MOUSE_MOTION -> {
                var motion = event.motion();
                x = (int) (motion.x() * scaleX);
                y = Display.getHeight() - 1 - (int) (motion.y() * scaleY);
                dx += motion.xrel();
                dy -= motion.yrel();
            }
            case SDL_EVENT_MOUSE_BUTTON_DOWN, SDL_EVENT_MOUSE_BUTTON_UP -> {
                var click = event.button();
                x = (int) (click.x() * scaleX);
                y = Display.getHeight() - 1 - (int) (click.y() * scaleY);
                button = switch (click.button()) {
                    case SDL_BUTTON_RIGHT -> 1;
                    case SDL_BUTTON_MIDDLE -> 2;
                    default -> click.button() - 1;
                };
                if (button < 0 || button >= pressed.length) return;
                down = click.down();
                pressed[button] = down;
            }
            case SDL_EVENT_MOUSE_WHEEL -> {
                wheel += event.wheel().y() * (event.wheel().direction() == SDL_MOUSEWHEEL_FLIPPED ? -120 : 120);
                scroll = (int) wheel;
                wheel -= scroll;
            }
            default -> { return; }
        }
        if (events.size() == 512) events.removeFirst();
        events.add(new Event(x, y, button, down, scroll));
    }

    public static void reset() {
        Arrays.fill(pressed, false);
        events.clear();
        dx = dy = wheel = 0;
    }
}
