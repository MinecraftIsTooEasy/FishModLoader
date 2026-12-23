package smoke;

import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;
import org.lwjgl.sdl.SDL_Event;
import static org.lwjgl.sdl.SDLEvents.*;
import static org.lwjgl.sdl.SDLScancode.*;

/** Drive the game's screenshot listener after the first menu frames. */
public final class MenuProbe {
    // Load through Knot so events reach the same SDL instance as the game window.
    public static class Keys {
        public static void screenshot() {
            try (var event = SDL_Event.calloc()) {
                event.key().type(SDL_EVENT_KEY_DOWN).scancode(SDL_SCANCODE_F2).down(true);
                if (!SDL_PushEvent(event)) throw new AssertionError("F2 dispatch failed");
            }
        }
    }

    private static void verifyPixels(java.awt.image.BufferedImage image) {
        int width = image.getWidth(), height = image.getHeight();
        int chinese = 0, latin = 0;
        for (int y = height * 45 / 100; y < height * 53 / 100; y++) {
            for (int x = width / 3; x < width * 2 / 3; x++) {
                int pixel = image.getRGB(x, y) & 0xffffff;
                if (pixel == 0x55ff55) chinese++;
                if (pixel == 0x55ffff) latin++;
            }
        }
        if (chinese < 30 || latin < 30) throw new AssertionError("Missing colored glyphs " + chinese + "/" + latin);
        int sky = image.getRGB(width / 12, height / 10);
        int water = image.getRGB(width / 5, height * 3 / 4);
        if ((sky & 255) < 130 || (water & 255) >= (sky & 255) - 25)
            throw new AssertionError("Missing or flipped panorama");
        System.out.println("Chinese/Latin glyph pixels " + chinese + "/" + latin);
    }

    public static void main(String[] args) throws Exception {
        boolean fresh = Boolean.getBoolean("probe.defaultRenderer");
        if (fresh && (System.getProperty("fish.renderer") != null || Files.exists(Path.of("config/fish-video.json"))))
            throw new AssertionError("Expected clean client startup");
        var main = Thread.currentThread();
        Thread.ofPlatform().daemon().start(() -> {
            try {
                for (int i = 0; i < 400; i++) {
                    Thread.sleep(100);
                    if (java.util.Arrays.stream(main.getStackTrace()).noneMatch(f -> f.getMethodName().equals("runGameLoop"))) continue;
                    var loader = main.getContextClassLoader();
                    var display = Class.forName("org.lwjglx.opengl.Display", false, loader);
                    if ((boolean) display.getMethod("isVulkan").invoke(null) != Boolean.getBoolean("probe.expectVulkan"))
                        throw new AssertionError("Unexpected active renderer");
                    if (fresh && (!"auto".equals(System.getProperty("fish.renderer"))
                            || (display.getMethod("fallbackReason").invoke(null) != null) == Boolean.getBoolean("probe.expectVulkan")))
                        throw new AssertionError("Default Auto selection or fallback failed");
                    if (fresh && (Boolean.getBoolean("fish.vulkan.terrainBudget") || Boolean.getBoolean("fish.vulkan.terrainBatch")
                            || Boolean.getBoolean("fish.vulkan.macPresenter") || Boolean.getBoolean("fish.vulkan.offscreen")))
                        throw new AssertionError("Optional Vulkan features must be off by default");
                    var mc = Class.forName("net.minecraft.Minecraft", false, loader);
                    var client = mc.getMethod("getMinecraft").invoke(null);
                    var screen = mc.getField("currentScreen").get(client);
                    if (screen == null || !screen.getClass().getSimpleName().equals("GuiMainMenu")) continue;
                    Thread.sleep(600);
                    var reload = mc.getDeclaredField("refreshTexturePacksScheduled");
                    reload.setAccessible(true);
                    reload.setBoolean(client, true);
                    for (int j = 0; j < 50 && reload.getBoolean(client); j++) Thread.sleep(100);
                    if (reload.getBoolean(client)) throw new AssertionError("Resource reload never started");
                    var buttons = Class.forName("net.minecraft.GuiScreen", false, loader).getDeclaredField("buttonList");
                    buttons.setAccessible(true);
                    int guarded = 0;
                    for (var button : (java.util.List<?>) buttons.get(screen)) {
                        var type = button.getClass();
                        int id = type.getField("id").getInt(button);
                        if (id == 1 || id == 2) {
                            if (!type.getField("enabled").getBoolean(button)) guarded++;
                            if (id == 1) type.getField("displayString").set(button, "§a中文测试 §bFishLoader");
                        }
                    }
                    if (guarded != (Boolean.getBoolean("fish.vulkan.menu") ? 2 : 0))
                        throw new AssertionError("Unexpected number of disabled world buttons " + guarded);
                    Thread.sleep(800);
                    Class.forName("smoke.MenuProbe$Keys", true, loader).getMethod("screenshot").invoke(null);
                    var folder = Path.of("screenshots");
                    for (int attempt = 0; attempt < 100; attempt++) {
                        Thread.sleep(100);
                        if (!Files.isDirectory(folder)) continue;
                        try (var files = Files.list(folder)) {
                            var file = files.filter(f -> f.toString().endsWith(".png")).findFirst();
                            if (file.isEmpty()) continue;
                            // ImageIO creates the file before it finishes writing the PNG.
                            byte[] png = Files.readAllBytes(file.get());
                            if (png.length < 12 || java.nio.ByteBuffer.wrap(png).getInt(png.length - 8) != 0x49454e44)
                                continue; // IEND
                            var image = ImageIO.read(new java.io.ByteArrayInputStream(png));
                            if (image == null) continue;
                            if (image.getWidth() != (int)display.getMethod("getFramebufferWidth").invoke(null)
                                    || image.getHeight() != (int)display.getMethod("getFramebufferHeight").invoke(null))
                                throw new AssertionError("Incorrect framebuffer size");
                            verifyPixels(image);
                            System.out.println("Menu screenshot " + image.getWidth() + "x" + image.getHeight());
                            Files.writeString(Path.of("verified.txt"), file.get().toString());
                            mc.getMethod("shutdown").invoke(client);
                            return;
                        }
                    }
                    throw new AssertionError("Missing screenshot");
                }
                throw new AssertionError("Timed out waiting for menu");
            } catch (Throwable failure) {
                failure.printStackTrace();
                System.exit(2);
            }
        });
        Class.forName("net.xiaoyu233.fml.relaunch.client.Main").getMethod("main", String[].class).invoke(null, (Object) args);
    }
}
