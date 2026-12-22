package smoke;

import org.lwjgl.opengl.GL11;
import org.lwjgl.sdl.SDL_Event;
import org.lwjgl.system.MemoryStack;
import org.lwjglx.input.Keyboard;
import org.lwjglx.input.Mouse;
import org.lwjglx.openal.AL;
import org.lwjglx.util.glu.GLU;
import org.lwjglx.util.glu.Sphere;
import org.lwjglx.opengl.Display;
import org.lwjglx.opengl.DisplayMode;
import org.lwjglx.opengl.GL11Compat;
import org.lwjglx.opengl.PixelFormat;

import static org.lwjgl.sdl.SDLEvents.*;
import static org.lwjgl.sdl.SDLMouse.SDL_BUTTON_RIGHT;
import static org.lwjgl.sdl.SDLScancode.SDL_SCANCODE_W;

public final class WindowProbe {
    public static void main(String[] args) throws Exception {
        Display.setTitle("FishLoader LWJGL 3 test");
        Display.setDisplayMode(new DisplayMode(480, 320));
        Display.setResizable(true);
        try {
            Display.setSwapInterval(0);
            Display.create(new PixelFormat().withDepthBits(24).withStencilBits(8));
            Display.Shared.create();
            Display.Shared.destroy();
            if (!Display.isCreated() || !Display.isCurrent() || !Display.isResizable()
                    || Display.isFullscreen() || !Display.isDirty() || Display.isDirty()
                    || Display.getAdapter() == null || Display.getVersion() == null
                    || !Display.getDesktopDisplayMode().isFullscreenCapable()
                    || Display.getDesktopDisplayMode().getBitsPerPixel() <= 0
                    || Display.getAvailableDisplayModes().length == 0
                    || GL11.glGetInteger(GL11.GL_STENCIL_BITS) < 8) throw new AssertionError("Display state");
            Display.swapBuffers();
            Display.update(false);
            Display.processMessages();
            Display.update();
            if (Display.getWidth() <= 0 || Display.getHeight() <= 0) throw new AssertionError("Empty window");

            GL11.glClearColor(0.25f, 0.5f, 0.75f, 1);
            GL11.glClear(GL11.GL_COLOR_BUFFER_BIT);
            try (var stack = MemoryStack.stackPush()) {
                var viewport = stack.mallocInt(4);
                GL11.glGetIntegerv(GL11.GL_VIEWPORT, viewport);
                int pixelsWide = viewport.get(2), pixelsHigh = viewport.get(3);
                if (Display.getPixelScaleFactor() != pixelsWide / 480f || Display.getWidth() != 480 || Display.getHeight() != 320
                        || Display.getFramebufferWidth() != pixelsWide || Display.getFramebufferHeight() != pixelsHigh) {
                    throw new AssertionError("Window coordinates or initial framebuffer size changed");
                }
                GL11Compat.glViewport(120, 80, 240, 160);
                GL11.glGetIntegerv(GL11.GL_VIEWPORT, viewport);
                if (viewport.get(0) != Math.round(pixelsWide / 4f) || viewport.get(1) != Math.round(pixelsHigh / 4f)
                        || viewport.get(2) != Math.round(pixelsWide / 2f) || viewport.get(3) != Math.round(pixelsHigh / 2f)) {
                    throw new AssertionError("Incorrect scaled viewport");
                }
                GL11Compat.glViewport(0, 0, Display.getWidth(), Display.getHeight());
                GL11.glGetIntegerv(GL11.GL_VIEWPORT, viewport);
                if (viewport.get(2) != pixelsWide || viewport.get(3) != pixelsHigh) {
                    throw new AssertionError("Incomplete framebuffer viewport");
                }
                var pixel = stack.malloc(4);
                GL11.glReadPixels(0, 0, 1, 1, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, pixel);
                if (Math.abs((pixel.get(1) & 255) - 128) > 1 || GL11.glGetError() != GL11.GL_NO_ERROR) {
                    throw new AssertionError("Unexpected framebuffer");
                }
                GL11.glMatrixMode(GL11.GL_PROJECTION);
                GL11.glLoadIdentity();
                GLU.gluPerspective(60, 1, 0.1f, 100);
                GL11.glMatrixMode(GL11.GL_MODELVIEW);
                GL11.glLoadIdentity();
                GLU.gluLookAt(0, 0, 4, 0, 0, 0, 0, 1, 0);
                GL11.glColor3f(1, 0, 0);
                new Sphere().draw(1, 16, 16);
                GL11.glReadPixels(pixelsWide / 2, pixelsHigh / 2, 1, 1, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, pixel);
                if ((pixel.get(0) & 255) < 250 || pixel.get(1) != 0 || GL11.glGetError() != GL11.GL_NO_ERROR)
                    throw new AssertionError("GLU sphere missing at viewport center");
                Keyboard.reset();
                Mouse.reset();
                var event = SDL_Event.calloc(stack);
                event.key().type(SDL_EVENT_KEY_DOWN).scancode(SDL_SCANCODE_W).key('w').down(true);
                Keyboard.key(event.key());
                Keyboard.text("w");
                Keyboard.text("中文");
                if (!Keyboard.next() || Keyboard.getEventKey() != 17 || Keyboard.getEventCharacter() != 'w'
                        || !Keyboard.isKeyDown(17) || !Keyboard.next() || Keyboard.getEventCharacter() != '中'
                        || !Keyboard.next() || Keyboard.getEventCharacter() != '文' || Keyboard.next()) {
                    throw new AssertionError("Incorrect key or text events");
                }
                event.button().type(SDL_EVENT_MOUSE_BUTTON_DOWN).button((byte) SDL_BUTTON_RIGHT).down(true).x(8).y(12);
                Mouse.accept(event);
                if (!Mouse.next() || Mouse.getEventButton() != 1 || !Mouse.isButtonDown(1)
                        || Mouse.getEventX() != 8 || Mouse.getEventY() != Display.getHeight() - 13) {
                    throw new AssertionError("Incorrect mouse event");
                }
            }
            Display.setDisplayMode(new DisplayMode(512, 352));
            if (!Display.wasResized() || Display.getWidth() != 512 || Display.getHeight() != 352)
                throw new AssertionError("Window resize failed");
            Display.setFullscreen(true);
            Display.update();
            if (!Display.isFullscreen() || !Display.isCurrent()) throw new AssertionError("Fullscreen failed");
            Display.setFullscreen(false);
            Display.update();
            if (Display.isFullscreen() || Display.getWidth() != 512 || Display.getHeight() != 352)
                throw new AssertionError("Window size not restored");
            AL.create();
            if (!AL.isCreated()) throw new AssertionError("OpenAL context missing");
            AL.destroy();
            Display.update();
            System.out.println("SDL3 window, input, framebuffer and OpenAL passed");
        } finally {
            AL.destroy();
            Display.destroy();
            if (Display.isCreated() || Display.isCurrent() || Display.isVisible()) throw new AssertionError("Display leaked");
        }
        try {
            Display.create();
            if (!Display.isCurrent() || Display.getAdapter() == null) throw new AssertionError("Display recreation failed");
            Display.setVSyncEnabled(false);
            Display.swapBuffers();
        } finally {
            Display.destroy();
        }
    }
}
