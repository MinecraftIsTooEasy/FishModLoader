package smoke;

import org.lwjgl.opengl.GL11;
import org.lwjgl.sdl.SDL_Event;
import org.lwjgl.system.MemoryStack;
import org.lwjglx.input.Keyboard;
import org.lwjglx.input.Mouse;
import org.lwjglx.openal.AL;
import org.lwjglx.opengl.Display;
import org.lwjglx.opengl.DisplayMode;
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
            Display.create(new PixelFormat().withDepthBits(24));
            Display.update();
            if (Display.getWidth() <= 0 || Display.getHeight() <= 0) throw new AssertionError("Empty window");

            GL11.glClearColor(0.25f, 0.5f, 0.75f, 1);
            GL11.glClear(GL11.GL_COLOR_BUFFER_BIT);
            try (var stack = MemoryStack.stackPush()) {
                var pixel = stack.malloc(4);
                GL11.glReadPixels(0, 0, 1, 1, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, pixel);
                if (Math.abs((pixel.get(1) & 255) - 128) > 1 || GL11.glGetError() != GL11.GL_NO_ERROR) {
                    throw new AssertionError("Unexpected framebuffer");
                }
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
                Mouse.accept(event, 2, 2);
                if (!Mouse.next() || Mouse.getEventButton() != 1 || !Mouse.isButtonDown(1)
                        || Mouse.getEventX() != 16 || Mouse.getEventY() != Display.getHeight() - 25) {
                    throw new AssertionError("Incorrect mouse event");
                }
            }
            AL.create();
            if (!AL.isCreated()) throw new AssertionError("OpenAL context missing");
            AL.destroy();
            Display.update();
            System.out.println("SDL3 window, input, framebuffer and OpenAL passed");
        } finally {
            AL.destroy();
            Display.destroy();
        }
    }
}
