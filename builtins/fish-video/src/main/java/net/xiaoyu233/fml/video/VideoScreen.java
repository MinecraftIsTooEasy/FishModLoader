package net.xiaoyu233.fml.video;

import net.minecraft.EnumOptions;
import net.minecraft.GameSettings;
import net.minecraft.GuiButton;
import net.minecraft.GuiScreen;
import net.minecraft.GuiSlider;
import net.minecraft.GuiVideoSettings;
import net.minecraft.I18n;
import net.xiaoyu233.fml.FishLoader;
import org.moddedmite.fishloader.config.VideoSettings;
import net.xiaoyu233.fml.config.VideoOption;
import org.lwjglx.opengl.Display;

import java.io.IOException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.HashMap;
import java.util.Map;

import static net.minecraft.EnumOptions.*;
import static net.xiaoyu233.fml.config.VideoOption.*;

/** The original screen still creates and handles every MITE option, including its locked gamma slider. */
@SuppressWarnings("unchecked")
public final class VideoScreen extends GuiVideoSettings {
    private static final int DONE = 200, RESET = 201, APPLY = 202, CLASSIC = 203, FPS = 204;
    private static final int TAB = 210, PRESET = 220, OPTION = 230;
    private static final int[] CAPS = {0, 30, 60, 75, 90, 120, 144, 165, 180, 240, 360, 480};
    private static final boolean MAC = System.getProperty("os.name", "").startsWith("Mac");
    private static final int INK = 0xf2f5f6, MUTED = 0xb4bec8, DISABLED = 0x89949d, MINT = 0x86e1c1;
    private static final int ROW = 150, RIGHT = 160, FIRST = 56, STEP = 24;
    private enum Style { TAB, SETTING, PRESET, ACTION, PRIMARY, RESET }
    private record Control(GuiButton button, int width, Style style, boolean selected) {}

    private enum Page {
        GENERAL("general", 54), QUALITY("quality", 52), PERFORMANCE("performance", 74),
        ADVANCED("advanced", 62), INFO("info", 52);
        final String key;
        final int width;
        Page(String key, int width) { this.key = key; this.width = width; }
    }

    private final GameSettings settings;
    private EnumSet<VideoOption> draft = VideoOption.saved();
    private final List<Control> controls = new ArrayList<>();
    private final Map<Integer, GuiButton> original = new HashMap<>();
    private int cap = VideoSettings.FPS_LIMIT.get();
    private Page page = Page.GENERAL;
    private int left, top;
    private boolean failed, restart;
    private long start;
    private int frames;
    private String timing = "...";

    public VideoScreen(GuiScreen parent, GameSettings settings) {
        super(parent, settings);
        this.settings = settings;
    }

    private static String tr(String key) { return I18n.getString("fish.video." + key); }

    // Use the running backend, even after a pending renderer change or automatic fallback.
    private static void restrictOpenGL(List<?> buttons) {
        if (!Display.isVulkan()) return;
        for (Object item : buttons) {
            if (item instanceof GuiButton button && button.id == ADVANCED_OPENGL.returnEnumOrdinal())
                button.enabled = false;
        }
    }

    @Override public void initGui() {
        super.initGui();
        restrictOpenGL(buttonList);
        original.clear();
        for (Object item : buttonList) {
            GuiButton button = (GuiButton) item;
            original.put(button.id, button);
        }
        buttonList.clear();
        controls.clear();
        left = width / 2 - 155;
        top = height / 2 - 86;
        int x = 0;
        for (Page tab : Page.values()) {
            add(TAB + tab.ordinal(), x, 24, tab.width, tr("tab." + tab.key), Style.TAB, page == tab);
            x += tab.width + 4;
        }
        switch (page) {
            case GENERAL -> {
                mite(RENDER_DISTANCE, 0);
                setting(FPS, 1, tr("fps"), cap <= 0 ? tr("unlimited") : cap + " FPS");
                mite(GUI_SCALE, 2);
                mite(ENABLE_VSYNC, 3);
                mite(VIEW_BOBBING, 4);
                mite(USE_FULLSCREEN, 5);
            }
            case QUALITY -> {
                mite(GRAPHICS, 0);
                mite(AMBIENT_OCCLUSION, 1);
                mite(RENDER_CLOUDS, 2);
                mite(PARTICLES, 3);
                mite(ANAGLYPH, 4);
                mite(GAMMA, 5);
            }
            case PERFORMANCE -> performance();
            case ADVANCED -> {
                mite(FRAMERATE_LIMIT, 0);
                mite(ADVANCED_OPENGL, 1);
                mite(USE_SERVER_TEXTURES, 2);
                add(CLASSIC, RIGHT, FIRST + STEP, ROW, tr("classic"), Style.ACTION, false);
            }
            case INFO -> { start = System.nanoTime(); frames = 0; timing = "..."; }
        }
        add(RESET, 0, 141, 110, tr("reset"), Style.RESET, false);
        add(APPLY, 146, 141, 78, tr("apply"), Style.ACTION, false).enabled =
                !draft.equals(VideoOption.saved()) || cap != VideoSettings.FPS_LIMIT.get();
        add(DONE, 230, 141, 80, I18n.getString("gui.done"), Style.PRIMARY, false);
        restart = false;
        for (VideoOption option : VideoOption.values()) restart |= option.requested() != draft.contains(option);
    }

    private void performance() {
        String[] presets = {"compatible", "balanced", "performance"};
        for (int i = 0; i < presets.length; i++) {
            boolean available = !VULKAN.locked() || VULKAN.requested() == (i != 0);
            add(PRESET + i, 105 * i, FIRST, 100, tr(presets[i]), Style.PRESET,
                    available && preset(i).equals(draft)).enabled = available;
        }
        option(VULKAN, 2, "renderer");
        option(BATCH, 3, "batch");
        option(BUDGET, 4, "budget");
        if (MAC) option(METAL, 5, "metal");
    }

    private boolean supported(VideoOption option) {
        return switch (option) {
            case METAL -> MAC && (!Display.isVulkan() || Display.metalAvailable());
            case BATCH -> !Display.isVulkan() || Display.terrainBatchAvailable();
            default -> true;
        };
    }

    private void option(VideoOption option, int slot, String key) {
        boolean on = draft.contains(option);
        String value = I18n.getString(on ? "options.on" : "options.off");
        if (option == VULKAN) value = !on ? "OpenGL" : forcedVulkan() ? "Vulkan" : tr("auto");
        setting(OPTION + option.ordinal(), slot, tr(key), value).enabled = !option.locked()
                && supported(option) && (option == VULKAN || draft.contains(VULKAN));
    }

    private void mite(EnumOptions option, int slot) {
        GuiButton button = original.get(option.returnEnumOrdinal());
        if (button == null) return;
        button.xPosition = left + slot % 2 * RIGHT;
        button.yPosition = top + FIRST + slot / 2 * STEP;
        buttonList.add(button);
        controls.add(new Control(button, ROW, Style.SETTING, false));
    }

    private GuiButton setting(int id, int slot, String label, String value) {
        return add(id, slot % 2 * RIGHT, FIRST + slot / 2 * STEP, ROW, label + ": " + value, Style.SETTING, false);
    }

    private GuiButton add(int id, int x, int y, int w, String label, Style style, boolean selected) {
        GuiButton button = new GuiButton(id, left + x, top + y, w, 20, label);
        buttonList.add(button);
        controls.add(new Control(button, w, style, selected));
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
            VideoOption.save(draft, cap);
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
            case RESET -> { draft = VideoOption.defaults(); cap = VideoSettings.FPS_LIMIT.defaultValue(); }
            case APPLY -> { if (apply()) settings.saveOptions(); }
            case DONE -> {
                if (apply()) super.actionPerformed(button);
                return;
            }
            case CLASSIC -> {
                mc.displayGuiScreen(!Display.isVulkan() ? new GuiVideoSettings(this, settings)
                        : new GuiVideoSettings(this, settings) {
                            @Override public void initGui() {
                                super.initGui();
                                restrictOpenGL(buttonList);
                            }
                        });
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
        int pad = Math.clamp(left, 4, 12);
        drawRect(left - pad, top - 1, left + 310 + pad, top + 174, 0x54000000);
        drawRect(left - pad, top - 3, left + 310 + pad, top + 172, 0xed10161c);
        // Pixel sliders beside the heading. The header is also the only place for transient status.
        for (int i = 0; i < 3; i++) {
            int y = top + 7 + i * 4, knob = left + (i == 1 ? 8 : 3);
            drawRect(left, y, left + 13, y + 1, 0xff86e1c1);
            drawRect(knob, y - 1, knob + 3, y + 2, 0xff86e1c1);
        }
        drawString(fontRenderer, screenTitle, left + 20, top + 7, INK);
        if (failed || restart) {
            String status = tr(failed ? "error" : "restart");
            drawString(fontRenderer, status, left + 310 - fontRenderer.getStringWidth(status), top + 7,
                    failed ? 0xff8989 : 0xffd886);
        }
        drawRect(left, top + 44, left + 310, top + 45, 0xff343d45);
        drawRect(left, top + 133, left + 310, top + 134, 0xff343d45);
        for (Control control : controls) drawControl(control, mouseX, mouseY);
        if (page == Page.INFO) diagnostics(Display.isVulkan() ? "Vulkan" : "OpenGL");
    }

    private void drawControl(Control control, int mouseX, int mouseY) {
        GuiButton button = control.button;
        if (!button.drawButton) return;
        // MITE locks its only slider. Leave live sliders to the native drag implementation.
        if (button instanceof GuiSlider && button.enabled) {
            button.drawButton(mc, mouseX, mouseY);
            return;
        }
        int x = button.xPosition, y = button.yPosition, w = control.width;
        boolean hover = button.enabled && mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + 20;
        int text = !button.enabled ? DISABLED : hover ? INK : MUTED;
        switch (control.style) {
            case TAB -> {
                if (hover) drawRect(x, y, x + w, y + 20, 0x12ffffff);
                if (control.selected) {
                    drawRect(x, y + 19, x + w, y + 21, 0xff86e1c1);
                    text = MINT;
                }
            }
            case SETTING -> {
                drawRect(x, y, x + w, y + 20, hover ? 0xff33444b : 0xff212b34);
                if (hover) drawRect(x, y, x + 2, y + 20, 0xff86e1c1);
                String label = button.displayString;
                int split = label.lastIndexOf(": ");
                if (split < 0) break;
                String value = label.substring(split + 2);
                int end = x + w - 7;
                boolean on = value.equals(I18n.getString("options.on"));
                if (on || value.equals(I18n.getString("options.off"))) {
                    drawSwitch(end, y + 6, on, button.enabled);
                    end -= 22;
                }
                value = fit(value, 78);
                int start = end - fontRenderer.getStringWidth(value);
                drawString(fontRenderer, fit(label.substring(0, split), start - x - 12), x + 7, y + 6, text);
                drawString(fontRenderer, value, start, y + 6, !button.enabled ? DISABLED : on ? MINT : INK);
                return;
            }
            case PRESET, ACTION -> {
                int color = control.selected ? 0xff225044 : hover ? 0xff3b4a55 : 0xff29343e;
                drawRect(x, y, x + w, y + 20, color);
                if (control.selected) text = MINT;
            }
            case PRIMARY -> {
                drawRect(x, y, x + w, y + 20, hover ? 0xff46937e : 0xff326e60);
                text = INK;
            }
            case RESET -> {
                drawString(fontRenderer, fit(button.displayString, w), x, y + 6, hover ? INK : MUTED);
                return;
            }
        }
        drawCenteredString(fontRenderer, fit(button.displayString, w - 4), x + w / 2, y + 6, text);
    }

    private void drawSwitch(int end, int y, boolean on, boolean enabled) {
        drawRect(end - 16, y, end, y + 8, enabled && on ? 0xff4ca98b : 0xff485560);
        int x = end - (on ? 7 : 15);
        drawRect(x, y + 1, x + 6, y + 7, enabled ? 0xffeef5f4 : 0xff89949d);
    }

    private String fit(String text, int max) {
        return fontRenderer.getStringWidth(text) <= max ? text : fontRenderer.trimStringToWidth(text, max - 10) + "...";
    }

    private void diagnostics(String backend) {
        long now = System.nanoTime();
        frames++;
        if (now - start >= 500_000_000L) {
            timing = String.format(java.util.Locale.ROOT, "%.2f ms", (now - start) / (frames * 1e6));
            start = now;
            frames = 0;
        }
        String fallback = Display.fallbackReason();
        detail(0, tr("active"), backend + " " + Display.getVersion());
        detail(1, tr("device"), Display.getAdapter());
        detail(2, tr("framebuffer"), Display.getFramebufferWidth() + " x " + Display.getFramebufferHeight());
        detail(3, tr("presentation"), Display.presenter());
        detail(4, tr("batch"), I18n.getString(Display.terrainBatching() ? "options.on" : "options.off"));
        detail(5, tr("timing"), timing);
        if (fallback != null) detail(6, tr("fallback"),
                fallback.contains("NoClassDefFoundError: org/lwjgl/") ? tr("fallback.help") : fallback);
    }

    private void detail(int row, String label, String value) {
        int y = top + 53 + row * (Display.fallbackReason() == null ? 13 : 11);
        drawString(fontRenderer, fit(label, 110), left + 5, y, MUTED);
        drawString(fontRenderer, fit(value, 185), left + 120, y, INK);
    }
}
