package org.lwjglx.opengl;

import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.sdl.SDL_DisplayMode;
import org.lwjgl.sdl.SDL_Event;
import org.lwjgl.system.MemoryStack;
import org.lwjglx.LWJGLException;
import org.lwjglx.input.Keyboard;
import org.lwjglx.input.Mouse;

import java.nio.ByteBuffer;
import java.util.concurrent.locks.LockSupport;

import static org.lwjgl.sdl.SDLError.SDL_GetError;
import static org.lwjgl.sdl.SDLEvents.*;
import static org.lwjgl.sdl.SDLInit.*;
import static org.lwjgl.sdl.SDLKeyboard.SDL_StartTextInput;
import static org.lwjgl.sdl.SDLPixels.SDL_PIXELFORMAT_RGBA32;
import static org.lwjgl.sdl.SDLStdinc.SDL_free;
import static org.lwjgl.sdl.SDLSurface.*;
import static org.lwjgl.sdl.SDLVideo.*;

/** R196 calls the display API on the thread running Minecraft.main. */
public final class Display {
    private static long window, context, nextFrame;
    private static boolean initialized, resizable, fullscreen, closeRequested, resized;
    private static String title = "Minecraft";
    private static DisplayMode mode = new DisplayMode(854, 480);
    private static ByteBuffer[] icons;
    private static int width, height;
    private static float scaleX = 1, scaleY = 1;

    private Display() {}

    private static void initVideo() {
        if (initialized) return;
        if (!SDL_Init(SDL_INIT_VIDEO)) throw new IllegalStateException("SDL video: " + SDL_GetError());
        initialized = true;
    }

    public static DisplayMode getDesktopDisplayMode() {
        initVideo();
        var desktop = SDL_GetDesktopDisplayMode(SDL_GetPrimaryDisplay());
        if (desktop == null) throw new IllegalStateException(SDL_GetError());
        return new DisplayMode(desktop);
    }

    public static DisplayMode[] getAvailableDisplayModes() {
        initVideo();
        var modes = SDL_GetFullscreenDisplayModes(SDL_GetPrimaryDisplay());
        if (modes == null) return new DisplayMode[]{getDesktopDisplayMode()};
        try {
            var result = new DisplayMode[modes.remaining()];
            for (int i = 0; i < result.length; i++) result[i] = new DisplayMode(SDL_DisplayMode.create(modes.get(i)));
            return result;
        } finally {
            SDL_free(modes);
        }
    }

    public static DisplayMode getDisplayMode() { return mode; }
    public static int getWidth() { return width; }
    public static int getHeight() { return height; }
    public static String getTitle() { return title; }
    public static boolean isCloseRequested() { return closeRequested; }
    public static boolean wasResized() { return resized; }
    public static boolean isActive() { return window != 0 && (SDL_GetWindowFlags(window) & SDL_WINDOW_INPUT_FOCUS) != 0; }

    public static void setTitle(String value) {
        title = value;
        if (window != 0) SDL_SetWindowTitle(window, title);
    }

    public static void setResizable(boolean enabled) {
        resizable = enabled;
        if (window != 0) SDL_SetWindowResizable(window, enabled);
    }

    public static void setVSyncEnabled(boolean enabled) {
        if (context != 0) SDL_GL_SetSwapInterval(enabled ? 1 : 0);
    }

    public static int setIcon(ByteBuffer[] images) {
        icons = images;
        if (window == 0) return 0;
        for (ByteBuffer image : images) {
            int size = (int) Math.sqrt(image.remaining() / 4);
            if (size == 0 || !image.isDirect()) continue;
            var surface = SDL_CreateSurfaceFrom(size, size, SDL_PIXELFORMAT_RGBA32, image, 4 * size);
            if (surface == null) continue;
            try {
                if (SDL_SetWindowIcon(window, surface)) return 1;
            } finally {
                SDL_DestroySurface(surface);
            }
        }
        return 0;
    }

    public static void setDisplayMode(DisplayMode value) {
        mode = value;
        if (window != 0 && !fullscreen) SDL_SetWindowSize(window, mode.width(), mode.height());
    }

    public static void setFullscreen(boolean enabled) throws LWJGLException {
        if (window == 0) {
            if (enabled) mode = getDesktopDisplayMode();
        } else {
            if (!SDL_SetWindowFullscreen(window, enabled)) throw new LWJGLException(SDL_GetError());
            if (!enabled) SDL_SetWindowSize(window, mode.width(), mode.height());
            SDL_SyncWindow(window);
        }
        fullscreen = enabled;
    }

    public static void create() throws LWJGLException { create(new PixelFormat()); }

    public static void create(PixelFormat format) throws LWJGLException {
        if (window != 0) throw new IllegalStateException("Display already created");
        initVideo();
        try {
            // MITE uses display lists, matrix stacks and client-side vertex arrays.
            SDL_GL_ResetAttributes();
            SDL_GL_SetAttribute(SDL_GL_DEPTH_SIZE, format.depthBits());
            SDL_GL_SetAttribute(SDL_GL_DOUBLEBUFFER, 1);
            long flags = SDL_WINDOW_OPENGL | (resizable ? SDL_WINDOW_RESIZABLE : 0)
                    | (fullscreen ? SDL_WINDOW_FULLSCREEN : 0);
            window = SDL_CreateWindow(title, mode.width(), mode.height(), flags);
            if (window == 0) throw new LWJGLException("SDL window: " + SDL_GetError());
            context = SDL_GL_CreateContext(window);
            if (context == 0) throw new LWJGLException("OpenGL context: " + SDL_GetError());
            GL.createCapabilities();
            System.out.println("FishLoader SDL3 / OpenGL " + GL11.glGetString(GL11.GL_VERSION)
                    + " / " + GL11.glGetString(GL11.GL_RENDERER));
            if (icons != null) setIcon(icons);
            SDL_StartTextInput(window);
            closeRequested = false;
            measure();
        } catch (Throwable failure) {
            destroy();
            throw failure;
        }
    }

    private static void measure() {
        try (var stack = MemoryStack.stackPush()) {
            var w = stack.callocInt(1);
            var h = stack.callocInt(1);
            if (!SDL_GetWindowSizeInPixels(window, w, h) || w.get(0) <= 0 || h.get(0) <= 0) return;
            width = w.get(0);
            height = h.get(0);
            if (SDL_GetWindowSize(window, w, h)) {
                scaleX = (float) width / Math.max(1, w.get(0));
                scaleY = (float) height / Math.max(1, h.get(0));
            }
        }
    }

    public static void update() {
        if (window == 0) return;
        SDL_GL_SwapWindow(window);
        resized = false;
        try (var stack = MemoryStack.stackPush()) {
            SDL_Event event = SDL_Event.malloc(stack);
            while (SDL_PollEvent(event)) {
                switch (event.type()) {
                    case SDL_EVENT_QUIT, SDL_EVENT_WINDOW_CLOSE_REQUESTED -> closeRequested = true;
                    case SDL_EVENT_WINDOW_PIXEL_SIZE_CHANGED, SDL_EVENT_WINDOW_RESIZED -> {
                        measure();
                        resized = true;
                    }
                    case SDL_EVENT_WINDOW_FOCUS_LOST -> {
                        Keyboard.reset();
                        Mouse.reset();
                    }
                    case SDL_EVENT_KEY_DOWN, SDL_EVENT_KEY_UP -> Keyboard.key(event.key());
                    case SDL_EVENT_TEXT_INPUT -> Keyboard.text(event.text().textString());
                    case SDL_EVENT_MOUSE_MOTION, SDL_EVENT_MOUSE_BUTTON_DOWN, SDL_EVENT_MOUSE_BUTTON_UP,
                         SDL_EVENT_MOUSE_WHEEL -> Mouse.accept(event, scaleX, scaleY);
                }
            }
        }
    }

    public static void grabMouse(boolean grabbed) {
        if (window != 0) org.lwjgl.sdl.SDLMouse.SDL_SetWindowRelativeMouseMode(window, grabbed);
    }

    public static void warpMouse(int x, int y) {
        if (window != 0) org.lwjgl.sdl.SDLMouse.SDL_WarpMouseInWindow(window, x / scaleX, (height - 1 - y) / scaleY);
    }

    public static void sync(int fps) {
        if (fps <= 0) return;
        long now = System.nanoTime();
        long period = 1_000_000_000L / fps;
        long remaining = nextFrame - now;
        if (remaining > 0 && remaining <= period) {
            LockSupport.parkNanos(remaining);
            nextFrame += period;
        } else {
            nextFrame = now + period;
        }
    }

    public static void destroy() {
        Keyboard.reset();
        Mouse.reset();
        if (context != 0) {
            GL.setCapabilities(null);
            SDL_GL_DestroyContext(context);
            context = 0;
        }
        if (window != 0) {
            SDL_DestroyWindow(window);
            window = 0;
        }
        if (initialized) {
            SDL_QuitSubSystem(SDL_INIT_VIDEO);
            initialized = false;
        }
    }
}
