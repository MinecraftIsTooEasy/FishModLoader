package org.lwjglx.vulkan;

import org.lwjgl.system.MemoryStack;
import org.lwjglx.graphics.FrameMetrics;
import org.lwjglx.graphics.Renderer;
import org.lwjglx.graphics.TerrainLightingScope;
import org.lwjglx.opengl.PixelFormat;

import static org.lwjgl.sdl.SDLError.SDL_GetError;
import static org.lwjgl.sdl.SDLVideo.*;

public final class VulkanRenderer implements Renderer {
    private VulkanContext vk;
    private Swapchain chain;
    private LegacyScene scene;

    public void beginLegacy() {
        if (!isCurrent() || scene != null) throw new IllegalStateException("Invalid legacy session");
        chain.requireLegacySupport();
        scene = new LegacyScene(vk, this);
        LegacyGL.attach(scene);
    }

    void publishCompleted() { chain.publishCompleted(); }

    public void beginChunkList(int id, int type) {
        if (VulkanContext.LAYER) publishCompleted();
        scene.beginChunkList(id, type);
    }
    public void releaseChunks() { scene.releaseChunks(); }

    public TerrainLightingScope beginTerrainLighting() {
        return isCurrent() && scene != null ? scene.beginTerrainLighting() : null;
    }

    public boolean terrainBatchAvailable() { return vk.supportsBatch; }
    public boolean metalAvailable() { return vk.supportsMetal; }
    public boolean terrainBatching() { return vk.maxBatch > 1; }
    public int staticUploads() { return scene.uploads; }
    private Thread owner;
    private long window;
    private boolean vsync = true, rebuild;
    private int width, height;

    @Override public long prepareWindow(PixelFormat format) {
        vk = new VulkanContext();
        vk.load();
        return SDL_WINDOW_VULKAN | SDL_WINDOW_HIDDEN;
    }

    @Override public void create(long window) {
        this.window = window;
        vk.create(window);
        owner = Thread.currentThread();
        if (!recreate()) throw new IllegalStateException("Vulkan surface has no drawable pixels");
        System.out.println("FishLoader SDL3 / Vulkan " + version() + " / " + adapter());
    }

    private boolean recreate() {
        try (var stack = MemoryStack.stackPush()) {
            var w = stack.callocInt(1);
            var h = stack.callocInt(1);
            if (!SDL_GetWindowSizeInPixels(window, w, h)) throw new IllegalStateException(SDL_GetError());
            width = w.get(0);
            height = h.get(0);
        }
        if (width <= 0 || height <= 0) return false;
        if (chain != null) chain.close();
        chain = new Swapchain(vk);
        rebuild = !chain.create(window, width, height, vsync);
        return !rebuild;
    }

    @Override public void resize(int width, int height) {
        if (width != this.width || height != this.height) rebuild = true;
    }

    @Override public void setSwapInterval(int interval) {
        boolean enabled = interval != 0;
        if (enabled != vsync) rebuild = true;
        vsync = enabled;
    }

    @Override public boolean present() {
        // In R196 F2 can read the completed scene before the next Display.update.
        if (scene != null && scene.presented) {
            scene.presented = false;
            if (scene.draws.isEmpty()) return true;
        }
        render(null);
        if (FrameMetrics.ENABLED && FrameMetrics.frame % 30 == 0) {
            try (var stack = MemoryStack.stackPush()) {
                var stats = org.lwjgl.util.vma.VmaTotalStatistics.calloc(stack);
                org.lwjgl.util.vma.Vma.vmaCalculateStatistics(vk.allocator, stats);
                FrameMetrics.allocatedBytes = stats.total().statistics().allocationBytes();
                FrameMetrics.allocations = stats.total().statistics().allocationCount();
            }
        }
        return true;
    }

    private void render(Readback readback) {
        if (!isCurrent()) throw new IllegalStateException("Vulkan window belongs to another thread");
        try { presentScene(readback); }
        finally { if (scene != null) scene.finishFrame(); }
    }

    private void presentScene(Readback readback) {
        if (FrameMetrics.ENABLED) {
            FrameMetrics.readback |= readback != null;
            FrameMetrics.rebuild |= rebuild;
        }
        if ((SDL_GetWindowFlags(window) & SDL_WINDOW_MINIMIZED) != 0) {
            rebuild = true;
            return;
        }
        if (rebuild && !recreate()) return;
        rebuild = !chain.draw(readback, scene);
        if (FrameMetrics.ENABLED && rebuild) FrameMetrics.rebuild = true;
    }

    /** Packed 8-bit pixels in surface order, top row first. */
    public record Capture(int width, int height, boolean bgra, byte[] pixels) {}

    boolean tracedNative() { return chain.tracedNative; }
    boolean nativeWater() { return chain.nativeWater; }
    boolean nativeBounce() { return chain.nativeBounce; }
    boolean traced() { return chain.traced; }
    boolean reusedHistory() { return chain.reusedHistory; }

    public Capture captureFrame() {
        try (var readback = new Readback()) {
            render(readback);
            return readback.result;
        }
    }

    @Override public boolean isCurrent() { return owner == Thread.currentThread(); }
    @Override public String adapter() { return vk.adapter; }
    @Override public String version() { return vk.version; }

    @Override public void close() {
        owner = null;
        if (chain != null) chain.close();
        chain = null;
        if (scene != null) {
            LegacyGL.detach();
            scene.close();
            scene = null;
        }
        if (vk != null) vk.close();
        vk = null;
        window = 0;
    }
}
