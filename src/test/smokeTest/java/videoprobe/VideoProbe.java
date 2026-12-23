package videoprobe;

import net.minecraft.*;
import net.xiaoyu233.fml.config.LoaderConfig;
import net.xiaoyu233.fml.config.VideoOption;
import net.xiaoyu233.fml.video.VideoScreen;
import org.lwjglx.opengl.Display;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Drive the real Options -> Video entry on the render thread in a disposable game directory. */
public final class VideoProbe {
    private static final Set<Integer> seen = new HashSet<>();
    private static int frames;
    private static long diagnosticStart;
    private static boolean bob;
    private static GuiScreen parent;

    @SuppressWarnings("unchecked")
    private static List<GuiButton> buttons(GuiScreen screen) throws Exception {
        var field = GuiScreen.class.getDeclaredField("buttonList");
        field.setAccessible(true);
        return (List<GuiButton>)field.get(screen);
    }

    private static GuiButton button(GuiScreen screen, int id) throws Exception {
        for (GuiButton b : buttons(screen)) if (b.id == id) return b;
        throw new AssertionError("Missing button " + id + " on " + screen);
    }

    private static void click(Minecraft mc, int id) throws Exception {
        GuiScreen screen = mc.currentScreen;
        GuiButton b = button(screen, id);
        if (!b.enabled) throw new AssertionError("Disabled " + b.displayString);
        var click = GuiScreen.class.getDeclaredMethod("mouseClicked", int.class, int.class, int.class);
        click.setAccessible(true);
        click.invoke(screen, b.xPosition + 3, b.yPosition + 3, 0);
    }

    private static void page(Minecraft mc, int id) throws Exception {
        click(mc, id);
        GuiScreen screen = mc.currentScreen;
        if (!(screen instanceof VideoScreen)) throw new AssertionError("Missing custom video screen");
        for (GuiButton b : buttons(screen)) {
            if (b.displayString.contains("fish.video.")) throw new AssertionError("Missing translation " + b.displayString);
            if (b.id < 100 && !seen.add(b.id)) throw new AssertionError("Repeated MITE option " + b.id);
            if (b.xPosition < 0 || b.yPosition < 0 || b.yPosition + 20 > screen.height)
                throw new AssertionError("Out of bounds " + b.displayString);
        }
        if (id != 214) mc.take_screenshot_next_tick = true;
    }

    private static void checkPacing(Minecraft mc, int cap) throws Exception {
        var getter = Minecraft.class.getDeclaredMethod("getLimitFramerate");
        getter.setAccessible(true);
        int previous = mc.gameSettings.limitFramerate;
        for (int mode = 1; mode <= 3; mode++) {
            mc.gameSettings.limitFramerate = mode;
            int gate = (int)getter.invoke(mc);
            int divisor = EntityRenderer.performanceToFps(mode);
            if (gate != cap || divisor <= 0 || cap > 0 && EntityRenderer.performanceToFps(gate) != cap)
                throw new AssertionError("MITE mode " + mode + " changed FPS cap " + cap);
        }
        mc.gameSettings.limitFramerate = previous;
    }

    public static void frame(Minecraft mc) throws Exception {
        if (frames == 42) {
            if (System.nanoTime() - diagnosticStart < 600_000_000L) return;
            mc.take_screenshot_next_tick = true;
        }
        if (++frames % 6 != 0) return;
        boolean vulkan = Boolean.getBoolean("probe.expectVulkan");
        boolean fallback = Boolean.getBoolean("probe.expectFallback");
        int initialCap = vulkan || fallback ? 144 : 120;
        switch (frames / 6) {
            case 1 -> {
                if (!(mc.currentScreen instanceof GuiMainMenu) || Display.isVulkan() != vulkan
                        || (Display.fallbackReason() != null) != fallback) throw new AssertionError("Wrong backend");
                if (VideoOption.VULKAN.locked() || VideoOption.VULKAN.requested() != (vulkan || fallback))
                    throw new AssertionError("Saved preference did not reach startup");
                if (vulkan && Display.terrainBatching() != Display.terrainBatchAvailable())
                    throw new AssertionError("Terrain batch selection");
                if (LoaderConfig.FPS_LIMIT.get() != initialCap)
                    throw new AssertionError("Saved cap did not reach startup");
                parent = new GuiOptions(mc.currentScreen, mc.gameSettings);
                mc.displayGuiScreen(parent);
            }
            case 2 -> {
                click(mc, 101);
                page(mc, 210);
                if (vulkan && (!button(mc.currentScreen, 210).displayString.contains("常规")
                        || !button(mc.currentScreen, EnumOptions.RENDER_DISTANCE.returnEnumOrdinal()).displayString.contains("渲染距离")))
                    throw new AssertionError("Missing Chinese labels");
                bob = mc.gameSettings.viewBobbing;
            }
            case 3 -> {
                click(mc, EnumOptions.VIEW_BOBBING.returnEnumOrdinal());
                if (bob == mc.gameSettings.viewBobbing) throw new AssertionError("MITE click ignored");
                page(mc, 211);
                GuiButton gamma = button(mc.currentScreen, EnumOptions.GAMMA.returnEnumOrdinal());
                if (gamma.enabled || !(gamma instanceof GuiSlider)) throw new AssertionError("Gamma lock changed");
            }
            case 4 -> page(mc, 212);
            case 5 -> page(mc, 213);
            case 6 -> {
                click(mc, 203);
                if (mc.currentScreen.getClass() != GuiVideoSettings.class) throw new AssertionError("Classic entry");
                var expected = new HashSet<Integer>();
                for (GuiButton b : buttons(mc.currentScreen)) if (b.id < 100) expected.add(b.id);
                if (expected.size() != 14 || !expected.equals(seen)) throw new AssertionError("Option mismatch " + seen);
            }
            case 7 -> {
                click(mc, 200);
                page(mc, 214);
                diagnosticStart = System.nanoTime();
            }
            case 8 -> {
                click(mc, 212);
                click(mc, 220);
                if (button(mc.currentScreen, 231).enabled) throw new AssertionError("OpenGL batch control");
                click(mc, 221);
                if (!button(mc.currentScreen, 232).enabled) throw new AssertionError("Budget inaccessible");
                click(mc, 222);
                click(mc, 210);
                click(mc, 204);
                click(mc, EnumOptions.GUI_SCALE.returnEnumOrdinal());
                if (!button(mc.currentScreen, 202).enabled) throw new AssertionError("Resize lost draft");
                click(mc, 202);
                if (!VideoOption.saved().contains(VideoOption.VULKAN) || !VideoOption.saved().contains(VideoOption.BUDGET)
                        || LoaderConfig.FPS_LIMIT.get() != (initialCap == 120 ? 144 : 165) || Display.isVulkan() != vulkan)
                    throw new AssertionError("Apply changed running renderer or lost draft");
                int saved = LoaderConfig.FPS_LIMIT.get();
                checkPacing(mc, saved);
                for (int i = 0; i < 12 && !button(mc.currentScreen, 204).displayString.endsWith(I18n.getString("fish.video.unlimited")); i++)
                    click(mc, 204);
                click(mc, 202);
                checkPacing(mc, 0);
                if (LoaderConfig.FPS_LIMIT.get() != 0) throw new AssertionError("Unlimited FPS missing");
                for (int i = 0; i < 12 && !button(mc.currentScreen, 204).displayString.endsWith(saved + " FPS"); i++)
                    click(mc, 204);
                click(mc, 202);
                checkPacing(mc, saved);
                click(mc, 201);
                if (!button(mc.currentScreen, 202).enabled || bob == mc.gameSettings.viewBobbing)
                    throw new AssertionError("Reset affected MITE");
                var escape = GuiScreen.class.getDeclaredMethod("keyTyped", char.class, int.class);
                escape.setAccessible(true);
                escape.invoke(mc.currentScreen, (char)0, 1);
            }
            case 9 -> {
                if (mc.currentScreen != parent) throw new AssertionError("Escape return");
                click(mc, 101);
                if (button(mc.currentScreen, 202).enabled || !VideoOption.saved().contains(VideoOption.VULKAN))
                    throw new AssertionError("Escape committed reset");
                click(mc, 200);
                if (mc.currentScreen != parent) throw new AssertionError("Done return");
                try (var shots = Files.list(Path.of("screenshots"))) {
                    if (shots.filter(p -> p.toString().endsWith(".png")).count() != 5)
                        throw new AssertionError("Expected one screenshot per tab");
                }
                Files.writeString(Path.of("verified.txt"), "14 native options, navigation and persistence passed");
                mc.shutdown();
            }
        }
    }
}
