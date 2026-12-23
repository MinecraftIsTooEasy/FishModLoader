package org.lwjglx.vulkan;

import org.joml.Vector4f;
import org.lwjgl.system.MemoryStack;
import org.lwjglx.vulkan.GraphicsPipeline.Variant;

import java.util.HashMap;
import java.util.Map;

import static org.lwjgl.vulkan.VK14.*;

/** Metal needs the reflected rays before its dispatch. KHR queries directly during the translucent draw. */
final class NativeWater implements AutoCloseable {
    private static final Vector4f CLEAR = new Vector4f();
    private final VulkanContext vk;
    private final int width, height;
    private final long layout;
    private final Map<LegacyScene.Style, GraphicsPipeline> capture = new HashMap<>(), reflect = new HashMap<>();
    final ColorTarget positions = new ColorTarget(), distances = new ColorTarget();
    private boolean disabled;

    NativeWater(VulkanContext vk, int width, int height, long layout) {
        this.vk = vk;
        this.width = width;
        this.height = height;
        this.layout = layout;
    }

    void create(MemoryStack stack) {
        positions.create(vk, width, height, TerrainTargets.GEOMETRY,
                VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT | VK_IMAGE_USAGE_SAMPLED_BIT, MetalRayScene.exportTexture(stack));
        distances.create(vk, width, height, VK_FORMAT_R32_SFLOAT,
                VK_IMAGE_USAGE_STORAGE_BIT | VK_IMAGE_USAGE_SAMPLED_BIT, MetalRayScene.exportTexture(stack));
    }

    private GraphicsPipeline pipeline(LegacyScene.Style style, LegacyTextures textures, Variant variant, int format) {
        var pipeline = new GraphicsPipeline(vk);
        try {
            pipeline.create(format, style, textures, variant, layout);
            return pipeline;
        } catch (Throwable failure) {
            pipeline.close();
            throw failure;
        }
    }

    GraphicsPipeline select(Frame frame, LegacyScene.Style style, long set) {
        var pipeline = reflect.get(style);
        pipeline.bindReflection(frame.cmd, set);
        return pipeline;
    }

    boolean prepare(Frame frame, LegacyScene scene, int from, long grid, int format) {
        if (disabled || !vk.nativeRays || !scene.grid.reflections || scene.grid.solidInstances == 0
                || !scene.grid.nearbyWater()) return false;
        boolean found = false;
        try {
            for (int i = from; i < scene.draws.size(); i++) {
                var draw = scene.draws.get(i);
                if (draw.terrainPass() != LegacyScene.WATER_PASS) continue;
                if (draw.mesh().dynamic != null) return false;
                found = true;
                reflect.computeIfAbsent(draw.style(), s -> pipeline(s, scene.textures, Variant.WATER_NATIVE, format));
                if (VulkanContext.MAC) capture.computeIfAbsent(draw.style(),
                        s -> pipeline(s, scene.textures, Variant.WATER_POSITION, TerrainTargets.GEOMETRY));
            }
        } catch (IllegalStateException | java.io.UncheckedIOException failure) {
            if (failure instanceof VulkanContext.DeviceLost) throw failure;
            disabled = true;
            System.err.println("FishLoader using voxel reflections: " + failure);
            return false;
        }
        if (!found || !VulkanContext.MAC) return found;

        // The preceding frame's fragment reads must finish before either texture is overwritten.
        Frame.transition(frame.cmd, positions.image, VK_IMAGE_LAYOUT_UNDEFINED, VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL,
                VK_PIPELINE_STAGE_2_ALL_COMMANDS_BIT, 0, VK_PIPELINE_STAGE_2_COLOR_ATTACHMENT_OUTPUT_BIT,
                VK_ACCESS_2_COLOR_ATTACHMENT_WRITE_BIT);
        Frame.transition(frame.cmd, distances.image, VK_IMAGE_LAYOUT_UNDEFINED, VK_IMAGE_LAYOUT_GENERAL,
                VK_PIPELINE_STAGE_2_ALL_COMMANDS_BIT, 0, VK_PIPELINE_STAGE_2_ALL_COMMANDS_BIT, VK_ACCESS_2_MEMORY_WRITE_BIT);
        // No depth writes or color blending. The original replay still owns depth, alpha, fog and ordering.
        GraphicsPipeline.begin(frame.cmd, positions.view, width, height, CLEAR, false, 0);
        for (int i = from; i < scene.draws.size(); i++) {
            var draw = scene.draws.get(i);
            if (draw.terrainPass() != LegacyScene.WATER_PASS) continue;
            var mesh = draw.mesh();
            int count = scene.pages == null ? 1 : frame.geometry.group(i);
            capture.get(draw.style()).draw(frame.cmd, width, height, draw, mesh.fixed.buffer,
                    count > 1 ? 0 : mesh.offset, frame.geometry.indices(), frame.geometry.stateSet, grid,
                    count > 1 ? frame.geometry.commands() : 0, count);
            i += count - 1;
        }
        vkCmdEndRendering(frame.cmd);
        Frame.transition(frame.cmd, positions.image, VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL, VK_IMAGE_LAYOUT_GENERAL,
                VK_PIPELINE_STAGE_2_COLOR_ATTACHMENT_OUTPUT_BIT, VK_ACCESS_2_COLOR_ATTACHMENT_WRITE_BIT,
                VK_PIPELINE_STAGE_2_ALL_COMMANDS_BIT, VK_ACCESS_2_MEMORY_READ_BIT);
        return true;
    }

    @Override public void close() {
        capture.values().forEach(GraphicsPipeline::close);
        reflect.values().forEach(GraphicsPipeline::close);
        positions.close(vk);
        distances.close(vk);
    }
}
