package org.lwjglx.vulkan;

import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.*;

import java.io.IOException;
import java.io.UncheckedIOException;

import static org.lwjgl.vulkan.VK14.*;
import static org.lwjglx.vulkan.VulkanContext.check;

/** Minimal dynamic-rendering pipeline. Vertex positions and colors come from gl_VertexIndex. */
final class TrianglePipeline implements AutoCloseable {
    private final VkDevice device;
    private long layout, pipeline;

    TrianglePipeline(VkDevice device) { this.device = device; }

    private long shader(String name) {
        try (var stream = TrianglePipeline.class.getResourceAsStream(name);
             var stack = MemoryStack.stackPush()) {
            if (stream == null) throw new IllegalStateException("Missing shader " + name);
            byte[] bytes = stream.readAllBytes();
            var info = VkShaderModuleCreateInfo.calloc(stack).sType$Default()
                    .pCode(stack.malloc(4, bytes.length).put(bytes).flip());
            var out = stack.mallocLong(1);
            check(vkCreateShaderModule(device, info, null, out), "Create shader " + name);
            return out.get(0);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    void create(int format) {
        long vert = 0, frag = 0;
        try (var stack = MemoryStack.stackPush()) {
            vert = shader("triangle.vert.spv");
            frag = shader("triangle.frag.spv");
            var stages = VkPipelineShaderStageCreateInfo.calloc(2, stack);
            var entry = stack.UTF8("main");
            stages.get(0).sType$Default().stage(VK_SHADER_STAGE_VERTEX_BIT).module(vert).pName(entry);
            stages.get(1).sType$Default().stage(VK_SHADER_STAGE_FRAGMENT_BIT).module(frag).pName(entry);

            var out = stack.mallocLong(1);
            check(vkCreatePipelineLayout(device, VkPipelineLayoutCreateInfo.calloc(stack).sType$Default(),
                    null, out), "Create pipeline layout");
            layout = out.get(0);
            var blend = VkPipelineColorBlendAttachmentState.calloc(1, stack);
            blend.get(0).colorWriteMask(VK_COLOR_COMPONENT_R_BIT | VK_COLOR_COMPONENT_G_BIT
                    | VK_COLOR_COMPONENT_B_BIT | VK_COLOR_COMPONENT_A_BIT);
            var info = VkGraphicsPipelineCreateInfo.calloc(1, stack);
            info.get(0).sType$Default().layout(layout).pStages(stages)
                    .pNext(VkPipelineRenderingCreateInfo.calloc(stack).sType$Default()
                            .pColorAttachmentFormats(stack.ints(format)))
                    .pVertexInputState(VkPipelineVertexInputStateCreateInfo.calloc(stack).sType$Default())
                    .pInputAssemblyState(VkPipelineInputAssemblyStateCreateInfo.calloc(stack).sType$Default()
                            .topology(VK_PRIMITIVE_TOPOLOGY_TRIANGLE_LIST))
                    .pViewportState(VkPipelineViewportStateCreateInfo.calloc(stack).sType$Default()
                            .viewportCount(1).scissorCount(1))
                    .pRasterizationState(VkPipelineRasterizationStateCreateInfo.calloc(stack).sType$Default()
                            .polygonMode(VK_POLYGON_MODE_FILL).cullMode(VK_CULL_MODE_NONE).lineWidth(1))
                    .pMultisampleState(VkPipelineMultisampleStateCreateInfo.calloc(stack).sType$Default()
                            .rasterizationSamples(VK_SAMPLE_COUNT_1_BIT))
                    .pColorBlendState(VkPipelineColorBlendStateCreateInfo.calloc(stack).sType$Default().pAttachments(blend))
                    .pDynamicState(VkPipelineDynamicStateCreateInfo.calloc(stack).sType$Default()
                            .pDynamicStates(stack.ints(VK_DYNAMIC_STATE_VIEWPORT, VK_DYNAMIC_STATE_SCISSOR)));
            check(vkCreateGraphicsPipelines(device, VK_NULL_HANDLE, info, null, out), "Create triangle pipeline");
            pipeline = out.get(0);
        } finally {
            if (frag != 0) vkDestroyShaderModule(device, frag, null);
            if (vert != 0) vkDestroyShaderModule(device, vert, null);
        }
    }

    void draw(VkCommandBuffer cmd, long view, int width, int height) {
        try (var stack = MemoryStack.stackPush()) {
            var color = VkRenderingAttachmentInfo.calloc(1, stack);
            color.get(0).sType$Default().imageView(view).imageLayout(VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL)
                    .loadOp(VK_ATTACHMENT_LOAD_OP_CLEAR).storeOp(VK_ATTACHMENT_STORE_OP_STORE)
                    .clearValue().color().float32(0, 0.01f).float32(1, 0.02f).float32(2, 0.04f).float32(3, 1f);
            var rendering = VkRenderingInfo.calloc(stack).sType$Default().layerCount(1).pColorAttachments(color);
            rendering.renderArea().extent().set(width, height);
            vkCmdBeginRendering(cmd, rendering);
            vkCmdBindPipeline(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, pipeline);
            var viewport = VkViewport.calloc(1, stack);
            viewport.get(0).width(width).height(height).maxDepth(1);
            vkCmdSetViewport(cmd, 0, viewport);
            var scissor = VkRect2D.calloc(1, stack);
            scissor.get(0).extent().set(width, height);
            vkCmdSetScissor(cmd, 0, scissor);
            vkCmdDraw(cmd, 3, 1, 0, 0);
            vkCmdEndRendering(cmd);
        }
    }

    @Override public void close() {
        if (pipeline != 0) vkDestroyPipeline(device, pipeline, null);
        if (layout != 0) vkDestroyPipelineLayout(device, layout, null);
    }
}
