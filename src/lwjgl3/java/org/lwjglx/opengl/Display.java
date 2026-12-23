package org.lwjglx.opengl;

import org.lwjgl.sdl.SDL_DisplayMode;
import org.lwjgl.sdl.SDL_Event;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.Platform;
import org.lwjglx.LWJGLException;
import org.lwjglx.graphics.FrameMetrics;
import org.lwjglx.graphics.Renderer;
import org.lwjglx.graphics.RendererMode;
import org.lwjglx.graphics.TerrainLightingScope;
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

/** MITE 196 calls the display API on the thread running Minecraft.main. */
public final class Display {
    private static Renderer renderer;
    private static long window, nextFrame, renderFrame, pacingNanos;

    public static long renderFrame() { return renderFrame; }
    public static long pacingNanos() { return pacingNanos; }

    private static boolean initialized, resizable, fullscreen, closeRequested, resized;
    private static boolean dirty;
    private static Integer swapInterval;
    private static int x = -1, y = -1;
    private static String title = "Minecraft";
    private static DisplayMode mode = new DisplayMode(854, 480);
    private static DisplayMode windowedMode = mode;
    private static ByteBuffer[] icons;
    // Minecraft and SDL input use window coordinates. The renderer uses framebuffer pixels.
    private static int width, height, framebufferWidth, framebufferHeight;

    private Display() {}

    /** Non-game callers cannot take ownership of the main SDL window. */
    public static final class Shared {
        private Shared() {}
        public static void create() throws LWJGLException {
            if (!isCurrent()) throw new LWJGLException("Minecraft display is not current on this thread");
        }
        public static void create(PixelFormat ignored) throws LWJGLException { create(); }
        public static void destroy() { /* Only Minecraft releases the shared context. */ }
    }

    private static void initVideo() {
        if (initialized) return;
        if (!SDL_Init(SDL_INIT_VIDEO)) throw new IllegalStateException("SDL video: " + SDL_GetError());
        initialized = true;
    }

    private static int currentDisplay() {
        initVideo();
        int display = window == 0 ? 0 : SDL_GetDisplayForWindow(window);
        return display != 0 ? display : SDL_GetPrimaryDisplay();
    }

    public static DisplayMode getDesktopDisplayMode() {
        var desktop = SDL_GetDesktopDisplayMode(currentDisplay());
        if (desktop == null) throw new IllegalStateException(SDL_GetError());
        return new DisplayMode(desktop);
    }

    public static DisplayMode[] getAvailableDisplayModes() {
        var modes = SDL_GetFullscreenDisplayModes(currentDisplay());
        if (modes == null) return new DisplayMode[]{getDesktopDisplayMode()};
        try {
            // SDL desktop fullscreen works even if the desktop is absent from the exclusive modes.
            var result = new DisplayMode[modes.remaining() + 1];
            for (int i = 0; i < modes.remaining(); i++) result[i] = new DisplayMode(SDL_DisplayMode.create(modes.get(i)));
            result[result.length - 1] = getDesktopDisplayMode();
            return result;
        } finally {
            SDL_free(modes);
        }
    }

    /** SDL owns a standalone window, so LWJGL 2 callers have no parent canvas. */
    public static java.awt.Canvas getParent() { return null; }
    public static DisplayMode getDisplayMode() { return mode; }
    public static int getWidth() { return width; }
    public static int getHeight() { return height; }
    public static int getFramebufferWidth() { return framebufferWidth; }
    public static int getFramebufferHeight() { return framebufferHeight; }
    public static String getTitle() { return title; }
    public static boolean isCloseRequested() { return closeRequested; }
    public static boolean wasResized() {
        // MITE 196 may pump events several times during a fullscreen transition before checking.
        boolean result = resized;
        resized = false;
        return result;
    }
    public static boolean isCreated() { return renderer != null && window != 0; }
    public static boolean isCurrent() { return isCreated() && renderer.isCurrent(); }
    public static boolean isResizable() { return resizable; }
    public static boolean isFullscreen() { return fullscreen; }
    public static boolean isVisible() {
        return window != 0 && (SDL_GetWindowFlags(window) & (SDL_WINDOW_MINIMIZED | SDL_WINDOW_HIDDEN)) == 0;
    }
    public static boolean isDirty() {
        boolean result = dirty;
        dirty = false;
        return result;
    }
    public static float getPixelScaleFactor() { return width == 0 ? 1f : (float) framebufferWidth / width; }
    public static int getX() { return x; }
    public static int getY() { return y; }
    public static void setLocation(int left, int top) {
        x = left;
        y = top;
        if (window != 0 && !fullscreen) SDL_SetWindowPosition(window, x, y);
    }
    public static String getAdapter() { return isCurrent() ? renderer.adapter() : null; }
    public static String getVersion() { return isCurrent() ? renderer.version() : null; }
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
        setSwapInterval(enabled ? 1 : 0);
    }

    public static void setSwapInterval(int interval) {
        swapInterval = interval;
        if (isCreated()) renderer.setSwapInterval(interval);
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
        if (value.width() <= 0 || value.height() <= 0) throw new IllegalArgumentException("Invalid window dimensions");
        mode = value;
        if (!value.isFullscreenCapable()) windowedMode = value;
        if (window != 0 && !fullscreen) {
            if (!SDL_SetWindowSize(window, mode.width(), mode.height())) throw new IllegalStateException(SDL_GetError());
            SDL_SyncWindow(window);
            measure();
            resized = true;
        }
    }

    public static void setDisplayModeAndFullscreen(DisplayMode value) throws LWJGLException {
        if (value.isFullscreenCapable()) {
            // Use SDL desktop fullscreen without changing the monitor's video mode.
            setFullscreen(true);
        } else {
            setDisplayMode(value);
            setFullscreen(false);
        }
    }

    public static void setFullscreen(boolean enabled) throws LWJGLException {
        if (fullscreen == enabled) return;
        DisplayMode target = enabled ? getDesktopDisplayMode() : windowedMode;
        if (window != 0) {
            if (enabled && width > 0 && height > 0) windowedMode = new DisplayMode(width, height);
            if (!SDL_SetWindowFullscreen(window, enabled)) throw new LWJGLException(SDL_GetError());
            SDL_SyncWindow(window);
            if (!enabled) {
                SDL_SetWindowSize(window, target.width(), target.height());
                SDL_SyncWindow(window);
            }
            measure();
            dirty = resized = true;
        }
        mode = target;
        fullscreen = enabled;
    }

    public static void create() throws LWJGLException { create(new PixelFormat()); }

    public static void create(PixelFormat format) throws LWJGLException {
        create(format, RendererMode.requested(), true);
    }

    private static String fallbackReason;

    public static String fallbackReason() { return fallbackReason; }

    public static boolean terrainBatchAvailable() {
        return renderer instanceof org.lwjglx.vulkan.VulkanRenderer vk && vk.terrainBatchAvailable();
    }

    public static boolean terrainBatching() {
        return renderer instanceof org.lwjglx.vulkan.VulkanRenderer vk && vk.terrainBatching();
    }

    public static boolean metalAvailable() {
        return renderer instanceof org.lwjglx.vulkan.VulkanRenderer vk && vk.metalAvailable();
    }

    public static String presenter() {
        return isVulkan() ? FrameMetrics.presenter : "OpenGL";
    }

    public static boolean isVulkan() {
        return renderer instanceof org.lwjglx.vulkan.VulkanRenderer;
    }

    /** May return null when auto selection fell back to OpenGL. Use with try-with-resources. */
    public static TerrainLightingScope beginTerrainLighting() {
        return renderer instanceof org.lwjglx.vulkan.VulkanRenderer vk ? vk.beginTerrainLighting() : null;
    }

    public static void beginChunkList(int id, int type) {
        if (renderer instanceof org.lwjglx.vulkan.VulkanRenderer vk) vk.beginChunkList(id, type);
        else org.lwjgl.opengl.GL11.glNewList(id, type);
    }

    public static void releaseChunks() {
        renderFrame += 2; // Break consecutive-frame history across world changes.
        if (renderer instanceof org.lwjglx.vulkan.VulkanRenderer vk) vk.releaseChunks();
    }

    // The standalone GPU probe exercises this same window lifecycle without starting MITE.
    static Renderer create(PixelFormat format, RendererMode policy) throws LWJGLException {
        return create(format, policy, false);
    }

    private static Renderer create(PixelFormat format, RendererMode policy, boolean game) throws LWJGLException {
        if (window != 0) throw new IllegalStateException("Display already created");
        try {
            fallbackReason = null;
            if (FrameMetrics.ENABLED) FrameMetrics.started = System.nanoTime();
            initVideo();
            try {
                openWindow(format, policy, game);
            } catch (LWJGLException | RuntimeException | LinkageError failure) {
                if (policy != RendererMode.AUTO) throw failure;
                fallbackReason = failure.toString();
                closeWindow();
                System.err.println("FishLoader: Vulkan startup failed, retrying OpenGL: " + failure);
                try {
                    openWindow(format, RendererMode.OPENGL, game);
                } catch (Throwable fallback) {
                    fallback.addSuppressed(failure);
                    throw fallback;
                }
            }
            return renderer;
        } catch (Throwable failure) {
            destroy();
            throw failure;
        }
    }

    private static void openWindow(PixelFormat format, RendererMode policy, boolean game) throws LWJGLException {
        renderer = policy.newRenderer();
        long flags = renderer.prepareWindow(format) | (resizable ? SDL_WINDOW_RESIZABLE : 0)
                | (fullscreen ? SDL_WINDOW_FULLSCREEN : 0);
        if (Platform.get() == Platform.MACOSX && Boolean.parseBoolean(System.getProperty("fish.lwjgl3.hidpi", "true"))) {
            flags |= SDL_WINDOW_HIGH_PIXEL_DENSITY;
        }
        window = SDL_CreateWindow(title, mode.width(), mode.height(), flags);
        if (window == 0) throw new LWJGLException("SDL window: " + SDL_GetError());
        if (!fullscreen && (x != -1 || y != -1)) SDL_SetWindowPosition(window, x, y);
        renderer.create(window);
        if (game && renderer instanceof org.lwjglx.vulkan.VulkanRenderer vulkan) vulkan.beginLegacy();
        if ((flags & SDL_WINDOW_HIDDEN) != 0 && !SDL_ShowWindow(window))
            throw new LWJGLException("SDL show window: " + SDL_GetError());
        if (swapInterval != null) renderer.setSwapInterval(swapInterval);
        dirty = true;
        if (icons != null) setIcon(icons);
        SDL_StartTextInput(window);
        closeRequested = false;
        measure();
        if (width == 0 || height == 0) throw new LWJGLException("Invalid SDL window size: " + SDL_GetError());
        resized = width != mode.width() || height != mode.height();
        System.out.println("FishLoader SDL3 window " + width + "x" + height
                + " / framebuffer " + framebufferWidth + "x" + framebufferHeight);
    }

    private static void measure() {
        try (var stack = MemoryStack.stackPush()) {
            var w = stack.callocInt(1);
            var h = stack.callocInt(1);
            if (SDL_GetWindowPosition(window, w, h)) {
                x = w.get(0);
                y = h.get(0);
            }
            if (!SDL_GetWindowSize(window, w, h) || w.get(0) <= 0 || h.get(0) <= 0) return;
            int logicalWidth = w.get(0), logicalHeight = h.get(0);
            if (!SDL_GetWindowSizeInPixels(window, w, h) || w.get(0) <= 0 || h.get(0) <= 0) return;
            width = logicalWidth;
            height = logicalHeight;
            if (framebufferWidth != w.get(0) || framebufferHeight != h.get(0)) {
                framebufferWidth = w.get(0);
                framebufferHeight = h.get(0);
                renderer.resize(framebufferWidth, framebufferHeight);
            }
        }
    }

    public static void swapBuffers() throws LWJGLException {
        if (!isCurrent()) throw new LWJGLException("Display context is not current");
        if (!renderer.present()) throw new LWJGLException(SDL_GetError());
        if (FrameMetrics.ENABLED) FrameMetrics.presented();
    }

    public static void update() { update(true); }

    public static void update(boolean pumpEvents) {
        if (window == 0) return;
        renderFrame++;
        if (renderer.present() && FrameMetrics.ENABLED) FrameMetrics.presented();
        if (pumpEvents) processMessages();
    }

    public static void processMessages() {
        if (window == 0) return;
        try (var stack = MemoryStack.stackPush()) {
            SDL_Event event = SDL_Event.malloc(stack);
            while (SDL_PollEvent(event)) {
                switch (event.type()) {
                    case SDL_EVENT_QUIT, SDL_EVENT_WINDOW_CLOSE_REQUESTED -> closeRequested = true;
                    case SDL_EVENT_WINDOW_MOVED -> {
                        x = event.window().data1();
                        y = event.window().data2();
                    }
                    case SDL_EVENT_WINDOW_EXPOSED -> dirty = true;
                    case SDL_EVENT_WINDOW_RESTORED, SDL_EVENT_WINDOW_PIXEL_SIZE_CHANGED, SDL_EVENT_WINDOW_RESIZED,
                         SDL_EVENT_WINDOW_DISPLAY_CHANGED, SDL_EVENT_WINDOW_DISPLAY_SCALE_CHANGED -> {
                        measure();
                        dirty = resized = true;
                    }
                    case SDL_EVENT_WINDOW_FOCUS_LOST -> {
                        Keyboard.reset();
                        Mouse.reset();
                    }
                    case SDL_EVENT_KEY_DOWN, SDL_EVENT_KEY_UP -> Keyboard.key(event.key());
                    case SDL_EVENT_TEXT_INPUT -> Keyboard.text(event.text().textString());
                    case SDL_EVENT_MOUSE_MOTION, SDL_EVENT_MOUSE_BUTTON_DOWN, SDL_EVENT_MOUSE_BUTTON_UP,
                         SDL_EVENT_MOUSE_WHEEL -> Mouse.accept(event);
                }
            }
        }
    }

    public static void grabMouse(boolean grabbed) {
        if (window != 0) org.lwjgl.sdl.SDLMouse.SDL_SetWindowRelativeMouseMode(window, grabbed);
    }

    public static void warpMouse(int x, int y) {
        if (window != 0) org.lwjgl.sdl.SDLMouse.SDL_WarpMouseInWindow(window, x, height - 1 - y);
    }

    public static void sync(int fps) {
        if (fps <= 0) return;
        long now = System.nanoTime();
        long period = 1_000_000_000L / fps;
        long remaining = nextFrame - now;
        if (remaining > 0 && remaining <= period) {
            LockSupport.parkNanos(remaining);
            pacingNanos += System.nanoTime() - now;
            nextFrame += period;
        } else {
            nextFrame = now + period;
        }
    }

    public static void destroy() {
        if (fullscreen) mode = windowedMode;
        dirty = resized = closeRequested = fullscreen = false;
        nextFrame = 0;
        Keyboard.reset();
        Mouse.reset();
        try {
            closeWindow();
        } finally {
            if (initialized) {
                SDL_QuitSubSystem(SDL_INIT_VIDEO);
                initialized = false;
            }
        }
    }

    private static void closeWindow() {
        width = height = framebufferWidth = framebufferHeight = 0;
        try {
            if (renderer != null) renderer.close();
        } finally {
            renderer = null;
            if (window != 0) {
                SDL_DestroyWindow(window);
                window = 0;
            }
        }
    }
}
