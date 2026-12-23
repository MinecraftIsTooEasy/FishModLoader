package videoprobe;

import net.minecraft.*;
import net.xiaoyu233.fml.FishLoader;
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
    private static int frames, sync, saved, mode;
    private static final boolean WORLD = Boolean.getBoolean("probe.videoWorld");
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
        mouseClick(screen, b);
    }

    private static void mouseClick(GuiScreen screen, GuiButton b) throws Exception {
        var click = GuiScreen.class.getDeclaredMethod("mouseClicked", int.class, int.class, int.class);
        click.setAccessible(true);
        click.invoke(screen, b.xPosition + 3, b.yPosition + 3, 0);
    }

    private static void checkAdvancedOpenGL(Minecraft mc) throws Exception {
        GuiButton b = button(mc.currentScreen, EnumOptions.ADVANCED_OPENGL.returnEnumOrdinal());
        if (!b.drawButton || b.enabled == Display.isVulkan())
            throw new AssertionError("Wrong Advanced OpenGL availability");
        boolean before = mc.gameSettings.advancedOpengl;
        mouseClick(mc.currentScreen, b);
        if (mc.gameSettings.advancedOpengl == before && b.enabled)
            throw new AssertionError("Advanced OpenGL click ignored on OpenGL");
        if (b.enabled) mouseClick(mc.currentScreen, b);
        if (mc.gameSettings.advancedOpengl != before) throw new AssertionError("Advanced OpenGL value changed");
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

    public static void recordSync(int fps) {
        if (sync != 0 || fps <= 0) throw new AssertionError("Bad sync call " + fps);
        sync = fps;
    }

    private static void setCap(Minecraft mc, int cap) throws Exception {
        String value = cap == 0 ? I18n.getString("fish.video.unlimited") : cap + " FPS";
        for (int i = 0; i < 12 && !button(mc.currentScreen, 204).displayString.endsWith(value); i++) click(mc, 204);
        click(mc, 202);
        if (LoaderConfig.FPS_LIMIT.get() != cap) throw new AssertionError("Failed to select " + value);
    }

    public static void frame(Minecraft mc) throws Exception {
        if (sync != LoaderConfig.FPS_LIMIT.get()) throw new AssertionError("Unexpected sync " + sync
                + " for MITE mode " + mc.gameSettings.limitFramerate + ", cap " + LoaderConfig.FPS_LIMIT.get());
        sync = 0;
        if (WORLD && frames == 6) {
            // Rendering can run far ahead of player initialization on a copied world.
            if (mc.thePlayer == null || mc.theWorld == null || mc.currentScreen != null || mc.thePlayer.ticksExisted < 60) return;
            parent = new GuiOptions(new GuiIngameMenu(), mc.gameSettings);
            mc.displayGuiScreen(parent);
        }
        if (frames == 42) {
            if (System.nanoTime() - diagnosticStart < 600_000_000L) return;
            mc.take_screenshot_next_tick = true;
        }
        if (++frames % 6 != 0) return;
        boolean vulkan = Boolean.getBoolean("probe.expectVulkan");
        boolean fallback = Boolean.getBoolean("probe.expectFallback");
        if (!FishLoader.hasMod("fish-video") || FishLoader.hasMod("fish-terrain") != (vulkan || fallback)) {
            throw new AssertionError("Unexpected client modules for saved renderer and terrain budget");
        }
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
                if (WORLD) {
                    mc.gameSettings.pauseOnLostFocus = false;
                    mc.launchIntegratedServer("VideoProbe", "VideoProbe",
                            new WorldSettings(7837L, EnumGameType.SURVIVAL, true, false, WorldType.DEFAULT, false));
                    return;
                }
                parent = new GuiOptions(mc.currentScreen, mc.gameSettings);
                mc.displayGuiScreen(parent);
            }
            case 2 -> {
                if (mc.currentScreen != parent) throw new AssertionError("Options screen closed before entering video settings");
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
            case 5 -> {
                String choice = vulkan || fallback ? I18n.getString("fish.video.auto") : "OpenGL";
                if (!button(mc.currentScreen, 230).displayString.endsWith(choice))
                    throw new AssertionError("Wrong renderer preference");
                click(mc, 230); // Pending renderer choice must not change the running backend's controls.
                page(mc, 213);
                checkAdvancedOpenGL(mc);
            }
            case 6 -> {
                click(mc, 203);
                if (!(mc.currentScreen instanceof GuiVideoSettings) || mc.currentScreen instanceof VideoScreen)
                    throw new AssertionError("Classic entry");
                checkAdvancedOpenGL(mc);
                mc.currentScreen.initGui();
                checkAdvancedOpenGL(mc);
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
                saved = LoaderConfig.FPS_LIMIT.get();
                mode = mc.gameSettings.limitFramerate;
                mc.gameSettings.limitFramerate = 1;
            }
            case 9, 10, 12, 13 -> mc.gameSettings.limitFramerate++;
            case 11 -> {
                setCap(mc, 0);
                mc.gameSettings.limitFramerate = 1;
            }
            case 14 -> {
                mc.gameSettings.limitFramerate = mode;
                setCap(mc, saved);
                System.out.println("Verified capped and unlimited frames in all MITE performance modes");
                click(mc, 212);
                click(mc, 220);
                click(mc, 201);
                if (!button(mc.currentScreen, 230).displayString.endsWith(I18n.getString("fish.video.auto")))
                    throw new AssertionError("Reset did not restore Auto");
                if (!button(mc.currentScreen, 202).enabled || bob == mc.gameSettings.viewBobbing)
                    throw new AssertionError("Reset affected MITE");
                var escape = GuiScreen.class.getDeclaredMethod("keyTyped", char.class, int.class);
                escape.setAccessible(true);
                escape.invoke(mc.currentScreen, (char)0, 1);
            }
            case 15 -> {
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
                if (WORLD) {
                    var server = mc.getIntegratedServer();
                    mc.theWorld.sendQuittingDisconnectingPacket();
                    server.initiateShutdown();
                    for (int i = 0; i < 600 && !server.isServerStopped(); i++) Thread.sleep(50);
                    if (!server.isServerStopped()) throw new AssertionError("Timed out saving video test world");
                    ThreadedFileIOBase.waitForFinish();
                    mc.loadWorld(null);
                }
                mc.shutdown();
            }
        }
    }
}
