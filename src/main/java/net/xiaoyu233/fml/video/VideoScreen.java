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
        GENERAL("General", "常规"), QUALITY("Quality", "画质"), PERFORMANCE("Speed", "性能"),
        ADVANCED("Advanced", "高级"), INFO("Details", "诊断");
        final String en, zh;
        Page(String en, String zh) { this.en = en; this.zh = zh; }
    }

    private final GameSettings settings;
    private final EnumSet<VideoOption> draft = VideoOption.saved();
    private final Map<Integer, String> tips = new HashMap<>();
    private final Map<Integer, GuiButton> original = new HashMap<>();
    private int cap = LoaderConfig.FPS_LIMIT.get();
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

    private String tr(String en, String zh) { return settings.language.startsWith("zh") ? zh : en; }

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
        for (Page tab : Page.values()) {
            String name = tr(tab.en, tab.zh);
            add(TAB + tab.ordinal(), 63 * tab.ordinal(), 20, 58, page == tab ? "§e" + name : name);
        }
        switch (page) {
            case GENERAL -> {
                option(VULKAN, 0, tr("Renderer", "渲染后端"),
                        tr("Prefer Vulkan 1.4 and fall back to OpenGL if startup fails.", "优先使用 Vulkan 1.4，启动失败时自动回退到 OpenGL。"));
                add(FPS, 160, 50, 150, tr("Loader cap", "实际帧率上限") + ": " + cap + " FPS");
                tips.put(FPS, tr("FishLoader FPS limit. Apply to change it now. Shift-click to go back.",
                        "FishLoader 实际帧率上限。应用后立即生效，按住 Shift 点击可反向选择。"));
                mite(RENDER_DISTANCE, 2, "Farther views require more terrain to be built and drawn.", "视距越远，需要构建和绘制的地形越多。");
                mite(FRAMERATE_LIMIT, 3, "Original MITE setting. FishLoader uses the separate FPS cap above.", "保留 MITE 原版帧率选项。实际帧率上限由上方 FishLoader 设置控制。");
                mite(GUI_SCALE, 4, "Change the size of menus and the in-game interface.", "调整菜单和游戏界面的大小。");
                mite(VIEW_BOBBING, 5, "Move the camera slightly when walking.", "走动时镜头轻微晃动。");
                mite(USE_FULLSCREEN, 6, "Switch between windowed and full screen.", "切换窗口和全屏显示。");
                mite(ENABLE_VSYNC, 7, "Sync to the display to reduce tearing. Metal presentation needs this off.", "同步显示器刷新以减少撕裂。Metal 呈现需要关闭此项。");
            }
            case QUALITY -> {
                mite(GRAPHICS, 0, "Fancy graphics add detail to leaves and other blocks.", "高品质画面为树叶等方块增加细节。");
                mite(AMBIENT_OCCLUSION, 1, "Blend light across block corners. Higher quality adds terrain work.", "平滑方块边角的光照。更高品质会增加地形构建开销。");
                mite(RENDER_CLOUDS, 2, "Show clouds when the view distance allows it.", "在视距允许时绘制云层。");
                mite(PARTICLES, 3, "Fewer particles can help during busy effects.", "减少粒子可降低特效密集时的渲染开销。");
                mite(ANAGLYPH, 4, "Red and cyan stereo rendering uses extra passes.", "红青立体显示会增加渲染次数。");
                mite(GAMMA, 5, "Brightness is locked by MITE.", "亮度由 MITE 固定，无法在这里更改。");
            }
            case PERFORMANCE -> performance();
            case ADVANCED -> {
                mite(ADVANCED_OPENGL, 0, "Original MITE occlusion setting. Support depends on the renderer.", "MITE 原版遮挡剔除设置，效果取决于渲染后端。");
                mite(USE_SERVER_TEXTURES, 1, "Allow resource packs offered by servers.", "允许使用服务器提供的资源包。");
                add(CLASSIC, 55, 98, 200, tr("Classic MITE settings...", "原版 MITE 视频设置..."));
                tips.put(CLASSIC, tr("Open the original video menu with all MITE controls.", "打开原版视频页面，保留 MITE 原有布局和全部选项。"));
            }
            case INFO -> { start = System.nanoTime(); frames = 0; timing = "..."; }
        }
        add(RESET, 0, 208, 110, tr("Reset Loader", "重置加载器选项"));
        tips.put(RESET, tr("Reset FishLoader video options only. MITE settings stay unchanged.", "仅重置 FishLoader 视频选项，保留所有 MITE 设置。"));
        add(APPLY, 115, 208, 90, tr("Apply", "应用")).enabled =
                !draft.equals(VideoOption.saved()) || cap != LoaderConfig.FPS_LIMIT.get();
        add(DONE, 210, 208, 100, I18n.getString("gui.done"));
        restart = false;
        for (VideoOption option : VideoOption.values()) restart |= option.requested() != draft.contains(option);
    }

    private void performance() {
        String[] labels = {tr("Compatible", "兼容"), tr("Balanced", "均衡"), tr("Performance", "性能")};
        for (int i = 0; i < 3; i++) add(PRESET + i, 105 * i, 50, 100, labels[i]);
        tips.put(PRESET, tr("Use OpenGL and disable optional Vulkan features.", "使用 OpenGL 并关闭可选 Vulkan 优化。"));
        tips.put(PRESET + 1, tr("Prefer Vulkan with terrain batching. Keep normal update timing.", "优先使用 Vulkan 和地形批处理，保留原版区块更新节奏。"));
        tips.put(PRESET + 2, tr("Add a terrain budget and Metal on supported Macs. Updates may arrive later.", "增加区块更新预算，在支持的 Mac 上启用 Metal 呈现。区块可能稍晚显示。"));
        option(VULKAN, 2, tr("Renderer", "渲染后端"), tr("Vulkan with automatic OpenGL fallback.", "启动 Vulkan 失败时自动切回 OpenGL。"));
        option(BATCH, 3, tr("Terrain batches", "地形批处理"), tr("Group compatible terrain draws to reduce CPU work.", "合并兼容的地形绘制命令，降低 CPU 提交开销。"));
        option(BUDGET, 4, tr("Update budget", "区块更新预算"), tr("Limit terrain work per frame. Smoother travel can delay chunk updates.", "限制单帧地形更新开销，移动时更平稳，但区块更新可能延后。"));
        if (MAC) option(METAL, 5, tr("Metal output", "Metal 呈现"), tr("Try IOSurface on macOS with VSync off. May add latency.", "关闭垂直同步后尝试使用 IOSurface，可能增加显示延迟。"));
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
        if (option.locked()) hint = tr("Set by launch argument ", "由启动参数指定 ") + "-D" + option.property;
        else if (!supported(option)) hint = tr("Unavailable on this device.", "当前设备不支持此功能。");
        else if (option != VULKAN && !draft.contains(VULKAN)) hint = tr("Select Vulkan first.", "请先选择 Vulkan。");
        else {
            tips.put(id, tr("Restart required. ", "重启生效。") + hint);
            return;
        }
        button.enabled = false;
        tips.put(id, hint);
    }

    private void mite(EnumOptions option, int slot, String en, String zh) {
        GuiButton button = original.get(option.returnEnumOrdinal());
        if (button == null) return;
        button.xPosition = left + slot % 2 * 160;
        button.yPosition = top + 50 + slot / 2 * 24;
        buttonList.add(button);
        tips.put(button.id, tr(en, zh));
    }

    private GuiButton add(int id, int x, int y, int w, String label) {
        GuiButton button = new GuiButton(id, left + x, top + y, w, 20, label);
        buttonList.add(button);
        return button;
    }

    private void preset(int index) {
        for (VideoOption option : VideoOption.values()) {
            if (option.locked()) continue;
            boolean enabled = index == 2 || index == 1 && (option == VULKAN || option == BATCH);
            if (enabled && supported(option) && (option == VULKAN || draft.contains(VULKAN))) draft.add(option);
            else draft.remove(option);
        }
    }

    private boolean apply() {
        try {
            if (cap != LoaderConfig.FPS_LIMIT.get()) LoaderConfig.INSTANCE.save(LoaderConfig.FPS_LIMIT, cap);
            VideoOption.save(draft);
            settings.saveOptions();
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
        else if (id >= PRESET && id < PRESET + 3) preset(id - PRESET);
        else if (id >= OPTION && id < OPTION + VideoOption.values().length) {
            VideoOption option = VideoOption.values()[id - OPTION];
            if (!draft.remove(option)) draft.add(option);
        } else switch (id) {
            case RESET -> { preset(0); cap = LoaderConfig.FPS_LIMIT.defaultValue(); }
            case APPLY -> apply();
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
        String status = restart ? tr("Restart required", "重启生效") : backend;
        drawString(fontRenderer, status, left + 308 - fontRenderer.getStringWidth(status), top + 4, restart ? GOLD : GREEN);
        int selected = left + 63 * page.ordinal();
        drawRect(selected, top + 40, selected + 58, top + 42, 0xffffd272);
        String hint = null;
        for (Object object : buttonList) {
            GuiButton button = (GuiButton) object;
            button.drawButton(mc, mouseX, mouseY);
            if (button.func_82252_a()) hint = tips.get(button.id);
        }
        if (page == Page.INFO) diagnostics(backend);
        drawRect(left, top + 149, left + 310, top + 201, 0x80000000);
        drawRect(left, top + 149, left + 2, top + 201, failed ? 0xffff7777 : 0xff84bda2);
        if (failed) hint = tr("Save failed. Check the config files and log.", "保存失败，请检查配置文件和日志。");
        if (hint == null) hint = page == Page.INFO && Display.fallbackReason() != null
                ? Display.fallbackReason()
                : tr("MITE settings take effect immediately. Apply or Done saves FishLoader changes.",
                "MITE 选项即时生效。点击“应用”或“完成”保存 FishLoader 的更改。");
        String info = page == Page.INFO && Display.fallbackReason() != null
                ? tr("Vulkan startup failed", "Vulkan 启动失败") : backend + "  /  " + Display.getAdapter();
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
        detail(0, tr("Active renderer", "当前渲染后端"), backend + " " + Display.getVersion());
        detail(1, tr("Graphics device", "显卡"), Display.getAdapter());
        detail(2, tr("Framebuffer", "帧缓冲尺寸"), Display.getFramebufferWidth() + " x " + Display.getFramebufferHeight());
        detail(3, tr("Presentation", "呈现方式"), Display.presenter());
        detail(4, tr("Terrain batches", "地形批处理"), I18n.getString(Display.terrainBatching() ? "options.on" : "options.off"));
        detail(5, tr("Menu frame time", "菜单平均帧时间"), timing);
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
