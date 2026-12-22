package org.lwjglx.vulkan;

import org.lwjgl.vulkan.VkDevice;

import java.util.HashMap;
import java.util.Map;

/** Device-local pipelines. Viewport and scissor are dynamic, and depth format and samples are fixed. */
final class GraphicsPipelines implements AutoCloseable {
    private final VkDevice device;
    private final Map<LegacyScene.Style, GraphicsPipeline> legacy = new HashMap<>();
    private GraphicsPipeline preview;
    private int format;

    GraphicsPipelines(VkDevice device) { this.device = device; }

    /** Called only after the previous swapchain and both of its frame slots have drained. */
    GraphicsPipeline configure(int colorFormat) {
        if (preview != null && format == colorFormat) return preview;
        close();
        format = colorFormat;
        preview = create(null, null);
        return preview;
    }

    // A renderer has one legacy session. Both descriptor layouts live until after this cache closes.
    GraphicsPipeline select(LegacyScene.Style style, LegacyTextures textures) {
        var existing = legacy.get(style);
        if (existing != null) return existing;
        var pipeline = create(style, textures);
        legacy.put(style, pipeline);
        return pipeline;
    }

    private GraphicsPipeline create(LegacyScene.Style style, LegacyTextures textures) {
        var pipeline = new GraphicsPipeline(device);
        try {
            pipeline.create(format, style, textures);
            return pipeline;
        } catch (Throwable failure) {
            pipeline.close();
            throw failure;
        }
    }

    @Override public void close() {
        legacy.values().forEach(GraphicsPipeline::close);
        legacy.clear();
        if (preview != null) preview.close();
        preview = null;
    }
}
