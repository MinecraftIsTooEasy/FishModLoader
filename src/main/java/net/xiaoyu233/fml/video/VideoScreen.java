package net.xiaoyu233.fml.video;

import net.minecraft.EnumOptions;
import net.minecraft.GameSettings;
import net.minecraft.GuiButton;
import net.minecraft.GuiScreen;
import net.minecraft.GuiVideoSettings;
import net.minecraft.I18n;
import net.xiaoyu233.fml.FishLoader;
import net.xiaoyu233.fml.config.LoaderConfig;
import net.xiaoyu233.fml.config.VideoOption;
import org.lwjglx.opengl.Display;

import java.io.IOException;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;

import static net.minecraft.EnumOptions.*;
import static net.xiaoyu233.fml.config.VideoOption.*;

/** The original screen still creates and handles every MITE option, including its locked gamma slider. */
@SuppressWarnings("unchecked")
public final class VideoScreen extends GuiVideoSettings {
    private static final int DONE = 200, RESET = 201, APPLY = 202, CLASSIC = 203, FPS = 204;
    private static final int TAB = 210, PRESET = 220, OPTION = 230;
    private static final int[] CAPS = {30, 60, 75, 90, 120, 144, 165, 180, 240, 360, 480};
    private static final boolean MAC = System.getProperty("os.name", "").startsWith("Mac");
    private static final int GOLD = 0xffdc83, LIGHT = 0xd4d9e0, GREEN = 0x9eea92;

    private enum Page {
        GENERAL("general", 54), QUALITY("quality", 52), PERFORMANCE("performance", 74),
        ADVANCED("advanced", 62), INFO("info", 52);
        final String key;
        final int width;
        Page(String key, int width) { this.key = key; this.width = width; }
    }

    private final GameSettings settings;
    private EnumSet<VideoOption> draft = VideoOption.saved();
    private final Map<Integer, String> tips = new HashMap<>();
    private final Map<Integer, GuiButton> original = new HashMap<>();
    private int cap = LoaderConfig.FPS_LIMIT.get();
    private Page page = Page.GENERAL;
    private int left, top, selected;
    private boolean failed, restart;
    private long start;
    private int frames;
    private String timing = "...";

    public VideoScreen(GuiScreen parent, GameSettings settings) {
        super(parent, settings);
        this.settings = settings;
    }

    private static String tr(String key) { return I18n.getString("fish.video." + key); }

    @Override public void initGui() {
        super.initGui();
        original.clear();
        for (Object item : buttonList) {
            GuiButton button = (GuiButton) item;
            original.put(button.id, button);
        }
        buttonList.clear();
        tips.clear();
        left = width / 2 - 155;
        top = height / 2 - 115;
        int x = 0;
        for (Page tab : Page.values()) {
            String name = tr("tab." + tab.key);
            if (tab == page) selected = left + x;
            add(TAB + tab.ordinal(), x, 20, tab.width, page == tab ? "§e" + name : name);
            x += tab.width + 4;
        }
        switch (page) {
            case GENERAL -> {
                option(VULKAN, 0, tr("renderer"), tr("renderer.hint"));
                add(FPS, 160, 50, 150, tr("fps") + ": " + cap + " FPS");
                tips.put(FPS, tr("fps.hint"));
                mite(RENDER_DISTANCE, 2, "hint.render_distance");
                mite(FRAMERATE_LIMIT, 3, "hint.framerate_limit");
                mite(GUI_SCALE, 4, "hint.gui_scale");
                mite(VIEW_BOBBING, 5, "hint.view_bobbing");
                mite(USE_FULLSCREEN, 6, "hint.use_fullscreen");
                mite(ENABLE_VSYNC, 7, "hint.enable_vsync");
            }
            case QUALITY -> {
                mite(GRAPHICS, 0, "hint.graphics");
                mite(AMBIENT_OCCLUSION, 1, "hint.ambient_occlusion");
                mite(RENDER_CLOUDS, 2, "hint.render_clouds");
                mite(PARTICLES, 3, "hint.particles");
                mite(ANAGLYPH, 4, "hint.anaglyph");
                mite(GAMMA, 5, "hint.gamma");
            }
            case PERFORMANCE -> performance();
            case ADVANCED -> {
                mite(ADVANCED_OPENGL, 0, "hint.advanced_opengl");
                mite(USE_SERVER_TEXTURES, 1, "hint.use_server_textures");
                add(CLASSIC, 55, 98, 200, tr("classic"));
                tips.put(CLASSIC, tr("classic.hint"));
            }
            case INFO -> { start = System.nanoTime(); frames = 0; timing = "..."; }
        }
        add(RESET, 0, 208, 110, tr("reset"));
        tips.put(RESET, tr("reset.hint"));
        add(APPLY, 115, 208, 90, tr("apply")).enabled =
                !draft.equals(VideoOption.saved()) || cap != LoaderConfig.FPS_LIMIT.get();
        add(DONE, 210, 208, 100, I18n.getString("gui.done"));
        restart = false;
        for (VideoOption option : VideoOption.values()) restart |= option.requested() != draft.contains(option);
    }

    private void performance() {
        String[] presets = {"compatible", "balanced", "performance"};
        for (int i = 0; i < presets.length; i++) {
            boolean available = !VULKAN.locked() || VULKAN.requested() == (i != 0);
            boolean selected = available && preset(i).equals(draft);
            String label = tr(presets[i]);
            add(PRESET + i, 105 * i, 50, 100, selected ? "§a" + label : label).enabled = available;
            String hint = MAC && i == 2 ? "performance.mac" : presets[i] + ".hint";
            tips.put(PRESET + i, available ? tr(hint) : tr("locked") + " -D" + VULKAN.overrideKey);
        }
        option(VULKAN, 2, tr("renderer"), tr("renderer.hint"));
        option(BATCH, 3, tr("batch"), tr("batch.hint"));
        option(BUDGET, 4, tr("budget"), tr("budget.hint"));
        if (MAC) option(METAL, 5, tr("metal"), tr("metal.hint"));
    }

    private boolean supported(VideoOption option) {
        return switch (option) {
            case METAL -> MAC && (!Display.isVulkan() || Display.metalAvailable());
            case BATCH -> !Display.isVulkan() || Display.terrainBatchAvailable();
            default -> true;
        };
    }

    private void option(VideoOption option, int slot, String label, String hint) {
        boolean on = draft.contains(option);
        String value = option == VULKAN ? (on ? "Vulkan" : "OpenGL") : I18n.getString(on ? "options.on" : "options.off");
        int id = OPTION + option.ordinal();
        GuiButton button = add(id, slot % 2 * 160, 50 + slot / 2 * 24, 150, label + ": " + value);
        if (option.locked()) hint = tr("locked") + " -D" + option.overrideKey;
        else if (!supported(option)) hint = tr("unsupported");
        else if (option != VULKAN && !draft.contains(VULKAN)) hint = tr("requiresVulkan");
        else {
            tips.put(id, tr("restart.hint") + " " + hint);
            return;
        }
        button.enabled = false;
        tips.put(id, hint);
    }

    private void mite(EnumOptions option, int slot, String hint) {
        GuiButton button = original.get(option.returnEnumOrdinal());
        if (button == null) return;
        button.xPosition = left + slot % 2 * 160;
        button.yPosition = top + 50 + slot / 2 * 24;
        buttonList.add(button);
        tips.put(button.id, tr(hint));
    }

    private GuiButton add(int id, int x, int y, int w, String label) {
        GuiButton button = new GuiButton(id, left + x, top + y, w, 20, label);
        buttonList.add(button);
        return button;
    }

    private EnumSet<VideoOption> preset(int index) {
        EnumSet<VideoOption> result = draft.clone();
        for (VideoOption option : VideoOption.values()) {
            if (option.locked()) continue;
            boolean enabled = index == 2 || index == 1 && (option == VULKAN || option == BATCH);
            if (enabled && supported(option) && (option == VULKAN || result.contains(VULKAN))) result.add(option);
            else result.remove(option);
        }
        return result;
    }

    private boolean apply() {
        try {
            if (cap != LoaderConfig.FPS_LIMIT.get()) LoaderConfig.INSTANCE.save(LoaderConfig.FPS_LIMIT, cap);
            VideoOption.save(draft);
            failed = false;
            return true;
        } catch (IOException | RuntimeException e) {
            FishLoader.LOGGER.error("Could not save video settings", e);
            failed = true;
            return false;
        }
    }

    @Override protected void actionPerformed(GuiButton button) {
        if (!button.enabled) return;
        int id = button.id;
        if (id < 100) {
            super.actionPerformed(button);
            return;
        }
        if (id >= TAB && id < TAB + Page.values().length) page = Page.values()[id - TAB];
        else if (id >= PRESET && id < PRESET + 3) draft = preset(id - PRESET);
        else if (id >= OPTION && id < OPTION + VideoOption.values().length) {
            VideoOption option = VideoOption.values()[id - OPTION];
            if (!draft.remove(option)) draft.add(option);
        } else switch (id) {
            case RESET -> { draft = preset(0); cap = LoaderConfig.FPS_LIMIT.defaultValue(); }
            case APPLY -> { if (apply()) settings.saveOptions(); }
            case DONE -> {
                if (apply()) super.actionPerformed(button);
                return;
            }
            case CLASSIC -> {
                mc.displayGuiScreen(new GuiVideoSettings(this, settings));
                return;
            }
            case FPS -> {
                int next = 0;
                while (next < CAPS.length && CAPS[next] < cap) next++;
                if (isShiftKeyDown()) next--;
                else if (next < CAPS.length && CAPS[next] == cap) next++;
                cap = CAPS[Math.floorMod(next, CAPS.length)];
            }
            default -> { return; }
        }
        initGui();
    }

    @Override protected void keyTyped(char key, int code) {
        // Escape discards uncommitted loader edits. MITE controls retain their normal live behavior.
        if (code == 1) super.actionPerformed(original.get(DONE));
        else super.keyTyped(key, code);
    }

    @Override public void drawScreen(int mouseX, int mouseY, float partialTick) {
        drawDefaultBackground();
        drawGradientRect(left - 5, top - 2, left + 315, top + 233, 0x830e1019, 0x99101117);
        drawString(fontRenderer, screenTitle, left + 2, top + 4, 0xffffff);
        String backend = Display.isVulkan() ? "Vulkan" : "OpenGL";
        String status = restart ? tr("restart") : backend;
        drawString(fontRenderer, status, left + 308 - fontRenderer.getStringWidth(status), top + 4, restart ? GOLD : GREEN);
        drawRect(selected, top + 40, selected + page.width, top + 42, 0xffffd272);
        String hint = null;
        for (Object object : buttonList) {
            GuiButton button = (GuiButton) object;
            button.drawButton(mc, mouseX, mouseY);
            if (button.func_82252_a()) hint = tips.get(button.id);
        }
        if (page == Page.INFO) diagnostics(backend);
        drawRect(left, top + 149, left + 310, top + 201, 0x80000000);
        drawRect(left, top + 149, left + 2, top + 201, failed ? 0xffff7777 : 0xff84bda2);
        if (failed) hint = tr("error");
        if (hint == null && page == Page.PERFORMANCE) {
            hint = draft.contains(METAL) && draft.contains(VULKAN) && settings.isVsyncEnabled() && MAC
                    ? tr("metal.vsync") : tr("presets");
        }
        boolean fallback = page == Page.INFO && Display.fallbackReason() != null;
        if (hint == null && fallback) {
            String reason = Display.fallbackReason();
            hint = reason.contains("NoClassDefFoundError: org/lwjgl/") ? tr("fallback.help") : reason;
        }
        if (hint == null) hint = tr("help");
        String info = fallback ? tr("fallback") : backend + "  /  " + Display.getAdapter();
        line(info, 8, 156, 294, failed ? 0xff9999 : GOLD);
        int y = 170;
        for (Object row : fontRenderer.listFormattedStringToWidth(hint, 294)) {
            line(row.toString(), 8, y, 294, LIGHT);
            if ((y += 10) > 190) break;
        }
    }

    private void diagnostics(String backend) {
        long now = System.nanoTime();
        frames++;
        if (now - start >= 500_000_000L) {
            timing = String.format(java.util.Locale.ROOT, "%.2f ms", (now - start) / (frames * 1e6));
            start = now;
            frames = 0;
        }
        detail(0, tr("active"), backend + " " + Display.getVersion());
        detail(1, tr("device"), Display.getAdapter());
        detail(2, tr("framebuffer"), Display.getFramebufferWidth() + " x " + Display.getFramebufferHeight());
        detail(3, tr("presentation"), Display.presenter());
        detail(4, tr("batch"), I18n.getString(Display.terrainBatching() ? "options.on" : "options.off"));
        detail(5, tr("timing"), timing);
    }

    private void detail(int row, String label, String value) {
        line(label, 5, 54 + row * 15, 110, LIGHT);
        line(value, 120, 54 + row * 15, 185, 0xffffff);
    }

    private void line(String text, int x, int y, int max, int color) {
        if (fontRenderer.getStringWidth(text) > max) text = fontRenderer.trimStringToWidth(text, max - 10) + "...";
        drawString(fontRenderer, text, left + x, top + y, color);
    }
}
