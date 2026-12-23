package org.lwjglx.vulkan;

import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.*;

import static org.lwjgl.vulkan.VK14.*;
import static org.lwjglx.vulkan.VulkanContext.check;

/** Shadows, optional diffuse bounce and reprojection share a dispatch and a pair of history images. */
final class ComputePipeline implements AutoCloseable {
    private final VulkanContext vk;
    final TerrainTargets targets;
    private final GraphicsPipeline composite, bounce;
    private long layout, pipeline;
    private final Matrix4f previousClip = new Matrix4f();
    private final Vector4f sun = new Vector4f();
    private final float[] lights = new float[32];
    private long session, revision;
    private int sequence;
    private double x, y, z;
    boolean usedHistory, usedNative;
    private NativeSun nativeSun;
    private long reflectionSet;

    NativeWater water() { return nativeSun == null ? null : nativeSun.water(); }

    GraphicsPipeline reflection(Frame frame, LegacyScene.Style style) {
        return water().select(frame, style, reflectionSet);
    }

    ComputePipeline(VulkanContext vk) {
        this.vk = vk;
        targets = new TerrainTargets(vk);
        composite = new GraphicsPipeline(vk);
        bounce = VulkanContext.GI ? new GraphicsPipeline(vk) : null;
    }

    void create(LegacyTextures textures, int width, int height, int format) {
        if (!vk.supportsCompute) throw new IllegalStateException("Missing compute queue, storage or independent blending");
        targets.create(width, height, format);
        composite.create(format, null, textures, GraphicsPipeline.Variant.COMPOSITE, targets.layout);
        if (bounce != null) bounce.create(format, null, textures, GraphicsPipeline.Variant.BOUNCE, targets.layout);
        try (var stack = MemoryStack.stackPush()) {
            var constants = VkPushConstantRange.calloc(1, stack);
            constants.get(0).stageFlags(VK_SHADER_STAGE_COMPUTE_BIT).size(96);
            var create = VkPipelineLayoutCreateInfo.calloc(stack).sType$Default().pPushConstantRanges(constants)
                    .pSetLayouts(stack.longs(textures.layout, textures.stateLayout, targets.layout));
            var out = stack.mallocLong(1);
            check(vkCreatePipelineLayout(vk.device, create, null, out), "Create compute layout");
            layout = out.get(0);
            pipeline = compile(vk, layout, VulkanContext.QUALITY ? "shadow-quality.comp.spv"
                    : bounce == null ? "shadow.comp.spv" : "shadow-gi.comp.spv");
        }
        if (vk.nativeRays) {
            var candidate = new NativeSun(vk);
            try {
                candidate.create(textures, targets, width, height);
                nativeSun = candidate;
            } catch (Throwable failure) {
                candidate.close();
                NativeSun.disable(vk, failure);
            }
        }
        System.out.println("FishLoader compute shadows " + (width + 1) / 2 + "x" + (height + 1) / 2
                + (bounce == null ? "" : " + diffuse bounce"));
    }

    static long compile(VulkanContext vk, long layout, String name) {
        long module = GraphicsPipeline.shader(vk.device, name);
        try (var stack = MemoryStack.stackPush()) {
            var out = stack.mallocLong(1);
            var info = VkComputePipelineCreateInfo.calloc(1, stack);
            info.get(0).sType$Default().layout(layout).stage().sType$Default()
                    .stage(VK_SHADER_STAGE_COMPUTE_BIT).module(module).pName(stack.UTF8("main"));
            check(vkCreateComputePipelines(vk.device, VK_NULL_HANDLE, info, null, out), "Create shadow compute pipeline");
            return out.get(0);
        } finally {
            vkDestroyShaderModule(vk.device, module, null);
        }
    }

    private static float section(double pos) { return (float) (Math.floor(pos / 16) * 16); }
    private static float offset(double pos) { return (float) (pos - Math.floor(pos / 16) * 16); }

    void trace(Frame frame, int slot, boolean acquired, TerrainLightingData data, long atlas, long grid, long view, int width, int height, boolean reflect) {
        targets.beforeTrace(frame.cmd);
        long extra = nativeSun == null ? 0 : nativeSun.trace(frame, slot, acquired, data, sequence, reflect);
        reflectionSet = reflect ? extra : 0;
        var cmd = frame.cmd;
        boolean switched = usedNative != (extra != 0);
        usedNative = extra != 0;
        long activeLayout = usedNative ? nativeSun.layout : layout;
        usedHistory = !switched && !data.reset && data.sessionId == session && revision == data.revision
                && Math.abs(x - data.x) < 4 && Math.abs(y - data.y) < 4 && Math.abs(z - data.z) < 4
                && sun.equals(data.sun, .003f) && data.sameLights(lights);
        try (var stack = MemoryStack.stackPush()) {
            var constants = stack.calloc(96);
            previousClip.get(0, constants);
            constants.putFloat(64, section(data.x) - section(x)).putFloat(68, section(data.y) - section(y))
                    .putFloat(72, section(data.z) - section(z)).putInt(80, sequence & 255).putInt(84, usedHistory ? 1 : 0);
            vkCmdBindPipeline(cmd, VK_PIPELINE_BIND_POINT_COMPUTE, usedNative ? nativeSun.pipeline : pipeline);
            vkCmdBindDescriptorSets(cmd, VK_PIPELINE_BIND_POINT_COMPUTE, activeLayout, 0,
                    usedNative ? stack.longs(atlas, grid, targets.set(), extra) : stack.longs(atlas, grid, targets.set()), null);
            vkCmdPushConstants(cmd, activeLayout, VK_SHADER_STAGE_COMPUTE_BIT, 0, constants);
            vkCmdDispatch(cmd, (width + 15) / 16, (height + 15) / 16, 1);
        }
        targets.afterTrace(cmd);
        GraphicsPipeline.begin(cmd, view, width, height, sun, true, 0);
        composite.composite(cmd, width, height, targets.set());
        if (data.indirect()) bounce.composite(cmd, width, height, targets.set());
    }

    void submitted(TerrainLightingData data, boolean visible) {
        targets.submitted();
        sequence++;
        session = visible ? data.sessionId : 0;
        revision = data.revision;
        x = data.x;
        y = data.y;
        z = data.z;
        previousClip.set(data.clip).translate(-offset(x), -offset(y), -offset(z));
        sun.set(data.sun);
        data.copyLights(lights);
    }

    void invalidate() { session = 0; }

    @Override public void close() {
        if (pipeline != 0) vkDestroyPipeline(vk.device, pipeline, null);
        if (layout != 0) vkDestroyPipelineLayout(vk.device, layout, null);
        if (bounce != null) bounce.close();
        composite.close();
        if (nativeSun != null) nativeSun.close();
        targets.close();
    }
}
