package org.lwjglx.vulkan;

import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.*;
import org.lwjglx.graphics.FrameMetrics;

import java.io.IOException;
import java.io.UncheckedIOException;

import static org.lwjgl.vulkan.VK14.*;
import static org.lwjglx.vulkan.VulkanContext.check;

/** The preview and legacy draws share the same dynamic rendering setup. */
final class GraphicsPipeline implements AutoCloseable {
    private final VkDevice device;
    private long layout, pipeline;

    GraphicsPipeline(VkDevice device) { this.device = device; }

    private long shader(String name) {
        try (var stream = GraphicsPipeline.class.getResourceAsStream(name);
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

    static final int PUSH_SIZE = 96;
    static final int STAGES = VK_SHADER_STAGE_VERTEX_BIT | VK_SHADER_STAGE_FRAGMENT_BIT;

    private static int factor(int gl) {
        return switch (gl) {
            case 0 -> VK_BLEND_FACTOR_ZERO;
            case 1 -> VK_BLEND_FACTOR_ONE;
            case 0x300 -> VK_BLEND_FACTOR_SRC_COLOR;
            case 0x301 -> VK_BLEND_FACTOR_ONE_MINUS_SRC_COLOR;
            case 0x302 -> VK_BLEND_FACTOR_SRC_ALPHA;
            case 0x303 -> VK_BLEND_FACTOR_ONE_MINUS_SRC_ALPHA;
            case 0x304 -> VK_BLEND_FACTOR_DST_ALPHA;
            case 0x305 -> VK_BLEND_FACTOR_ONE_MINUS_DST_ALPHA;
            case 0x306 -> VK_BLEND_FACTOR_DST_COLOR;
            case 0x307 -> VK_BLEND_FACTOR_ONE_MINUS_DST_COLOR;
            default -> throw new UnsupportedOperationException("GL blend factor " + gl);
        };
    }

    void create(int format, LegacyScene.Style style, LegacyTextures textures) {
        long start = FrameMetrics.ENABLED ? System.nanoTime() : 0;
        long vert = 0, frag = 0;
        try (var stack = MemoryStack.stackPush()) {
            String name = style == null ? "triangle" : "legacy";
            vert = shader(name + ".vert.spv");
            frag = shader(name + ".frag.spv");
            var stages = VkPipelineShaderStageCreateInfo.calloc(2, stack);
            var entry = stack.UTF8("main");
            stages.get(0).sType$Default().stage(VK_SHADER_STAGE_VERTEX_BIT).module(vert).pName(entry);
            stages.get(1).sType$Default().stage(VK_SHADER_STAGE_FRAGMENT_BIT).module(frag).pName(entry);

            var out = stack.mallocLong(1);
            var layoutInfo = VkPipelineLayoutCreateInfo.calloc(stack).sType$Default();
            var blend = VkPipelineColorBlendAttachmentState.calloc(1, stack);
            blend.get(0).colorWriteMask(15);
            var input = VkPipelineVertexInputStateCreateInfo.calloc(stack).sType$Default();
            if (style != null) {
                var constants = VkPushConstantRange.calloc(1, stack);
                constants.get(0).stageFlags(STAGES).size(PUSH_SIZE);
                layoutInfo.pPushConstantRanges(constants).pSetLayouts(stack.longs(textures.layout, textures.layout, textures.stateLayout));
                int src = factor(style.source()), dst = factor(style.destination());
                blend.get(0).colorWriteMask(style.colorMask()).blendEnable(src != VK_BLEND_FACTOR_ONE || dst != VK_BLEND_FACTOR_ZERO)
                        .srcColorBlendFactor(src).dstColorBlendFactor(dst).srcAlphaBlendFactor(src).dstAlphaBlendFactor(dst);
                // GuiTextField selects with blue OR_REVERSE. Blend white with 1 - dst,
                // then add back the blue and alpha channels. No optional logicOp feature needed.
                if (style.selection()) {
                    blend.get(0).blendEnable(true).srcColorBlendFactor(VK_BLEND_FACTOR_ONE_MINUS_DST_COLOR)
                            .dstColorBlendFactor(VK_BLEND_FACTOR_CONSTANT_COLOR)
                            .srcAlphaBlendFactor(VK_BLEND_FACTOR_ONE).dstAlphaBlendFactor(VK_BLEND_FACTOR_ZERO);
                }
                var binding = VkVertexInputBindingDescription.calloc(1, stack);
                binding.get(0).stride(VertexArrays.STRIDE).inputRate(VK_VERTEX_INPUT_RATE_VERTEX);
                var attributes = VkVertexInputAttributeDescription.calloc(6, stack);
                attributes.get(0).location(0).format(VK_FORMAT_R32G32B32_SFLOAT);
                attributes.get(1).location(1).format(VK_FORMAT_R32G32_SFLOAT).offset(12);
                attributes.get(2).location(2).format(VK_FORMAT_R8G8B8A8_UNORM).offset(20);
                attributes.get(3).location(3).format(VK_FORMAT_R8G8B8A8_SNORM).offset(24);
                attributes.get(4).location(4).format(VK_FORMAT_R16G16_SINT).offset(28);
                attributes.get(5).location(5).format(VK_FORMAT_R32_SFLOAT).offset(24);
                input.pVertexBindingDescriptions(binding).pVertexAttributeDescriptions(attributes);
            }
            check(vkCreatePipelineLayout(device, layoutInfo, null, out), "Create pipeline layout");
            layout = out.get(0);
            var info = VkGraphicsPipelineCreateInfo.calloc(1, stack);
            info.get(0).sType$Default().layout(layout).pStages(stages)
                    .pNext(VkPipelineRenderingCreateInfo.calloc(stack).sType$Default()
                            .depthAttachmentFormat(style == null ? VK_FORMAT_UNDEFINED : DepthTarget.FORMAT)
                            .pColorAttachmentFormats(stack.ints(format)))
                    .pVertexInputState(input)
                    .pInputAssemblyState(VkPipelineInputAssemblyStateCreateInfo.calloc(stack).sType$Default()
                            .primitiveRestartEnable(style != null && (style.topology() == VK_PRIMITIVE_TOPOLOGY_TRIANGLE_STRIP
                                    || style.topology() == VK_PRIMITIVE_TOPOLOGY_LINE_STRIP))
                            .topology(style == null ? VK_PRIMITIVE_TOPOLOGY_TRIANGLE_LIST : style.topology()))
                    .pViewportState(VkPipelineViewportStateCreateInfo.calloc(stack).sType$Default()
                            .viewportCount(1).scissorCount(1))
                    .pDepthStencilState(VkPipelineDepthStencilStateCreateInfo.calloc(stack).sType$Default()
                            .depthTestEnable(style != null && style.depth() >= 0)
                            .depthWriteEnable(style != null && style.writeDepth())
                            .depthCompareOp(style == null ? VK_COMPARE_OP_ALWAYS : Math.max(style.depth(), 0)))
                    .pRasterizationState(VkPipelineRasterizationStateCreateInfo.calloc(stack).sType$Default()
                            .polygonMode(VK_POLYGON_MODE_FILL).cullMode(style == null ? VK_CULL_MODE_NONE : style.cull())
                            .frontFace(VK_FRONT_FACE_COUNTER_CLOCKWISE).depthBiasEnable(style != null && style.bias()).lineWidth(1))
                    .pMultisampleState(VkPipelineMultisampleStateCreateInfo.calloc(stack).sType$Default()
                            .rasterizationSamples(VK_SAMPLE_COUNT_1_BIT))
                    .pColorBlendState(VkPipelineColorBlendStateCreateInfo.calloc(stack).sType$Default().pAttachments(blend)
                            .blendConstants(2, 1).blendConstants(3, 1))
                    .pDynamicState(VkPipelineDynamicStateCreateInfo.calloc(stack).sType$Default()
                            .pDynamicStates(stack.ints(VK_DYNAMIC_STATE_VIEWPORT, VK_DYNAMIC_STATE_SCISSOR, VK_DYNAMIC_STATE_DEPTH_BIAS)));
            check(vkCreateGraphicsPipelines(device, VK_NULL_HANDLE, info, null, out), "Create " + name + " pipeline");
            pipeline = out.get(0);
            if (FrameMetrics.ENABLED) {
                FrameMetrics.pipelines++;
                FrameMetrics.pipelineNanos += System.nanoTime() - start;
            }
        } finally {
            if (frag != 0) vkDestroyShaderModule(device, frag, null);
            if (vert != 0) vkDestroyShaderModule(device, vert, null);
        }
    }

    static void begin(Frame frame, long view, int width, int height, org.joml.Vector4f clear, boolean load, long depthView) {
        try (var stack = MemoryStack.stackPush()) {
            var color = VkRenderingAttachmentInfo.calloc(1, stack);
            color.get(0).sType$Default().imageView(view).imageLayout(VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL)
                    .loadOp(load ? VK_ATTACHMENT_LOAD_OP_LOAD : VK_ATTACHMENT_LOAD_OP_CLEAR).storeOp(VK_ATTACHMENT_STORE_OP_STORE)
                    .clearValue().color().float32(0, clear.x).float32(1, clear.y).float32(2, clear.z).float32(3, clear.w);
            var rendering = VkRenderingInfo.calloc(stack).sType$Default().layerCount(1).pColorAttachments(color);
            if (depthView != 0) {
                var depth = VkRenderingAttachmentInfo.calloc(stack).sType$Default().imageView(depthView)
                        .imageLayout(VK_IMAGE_LAYOUT_DEPTH_STENCIL_ATTACHMENT_OPTIMAL)
                        .loadOp(load ? VK_ATTACHMENT_LOAD_OP_LOAD : VK_ATTACHMENT_LOAD_OP_CLEAR)
                        .storeOp(VK_ATTACHMENT_STORE_OP_STORE);
                depth.clearValue().depthStencil().depth(1);
                rendering.pDepthAttachment(depth);
            }
            rendering.renderArea().extent().set(width, height);
            vkCmdBeginRendering(frame.cmd, rendering);
            frame.bindings.reset();
        }
    }

    static void clearDepth(VkCommandBuffer cmd, int width, int height) {
        try (var stack = MemoryStack.stackPush()) {
            var attachments = VkClearAttachment.calloc(1, stack);
            attachments.get(0).aspectMask(VK_IMAGE_ASPECT_DEPTH_BIT).clearValue().depthStencil().depth(1);
            var rects = VkClearRect.calloc(1, stack);
            rects.get(0).layerCount(1).rect().extent().set(width, height);
            vkCmdClearAttachments(cmd, attachments, rects);
        }
    }

    /** Owned by one frame slot. Each rendering segment starts with no assumed command state. */
    static final class Bindings {
        private long pipeline, layout, texture, lightmap, state, buffer, offset, indices;
        private LegacyScene.View view;
        private float units, factor;

        void reset() {
            pipeline = layout = buffer = indices = VK_NULL_HANDLE;
            view = null;
            units = Float.NaN;
        }
    }

    void draw(Frame frame, int width, int height, LegacyScene.Draw draw, long buffer, long offset, long indices, long stateSet) {
        var view = draw == null ? null : draw.view();
        if (view != null && (view.width() <= 0 || view.height() <= 0)) return;
        var cmd = frame.cmd;
        var bound = frame.bindings;
        if (FrameMetrics.REBIND) bound.reset();
        boolean first = bound.pipeline == VK_NULL_HANDLE;
        try (var stack = MemoryStack.stackPush()) {
            if (FrameMetrics.DETAIL && draw == null) FrameMetrics.requestedCommands += 3;
            if (bound.pipeline != pipeline) {
                vkCmdBindPipeline(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, pipeline);
                bound.pipeline = pipeline;
                if (FrameMetrics.DETAIL) FrameMetrics.stateCommands++;
            }
            // Every pipeline here declares viewport, scissor and depth bias dynamic.
            if (first || !java.util.Objects.equals(bound.view, view)) {
                var viewport = VkViewport.calloc(1, stack);
                viewport.get(0).width(width).height(height).maxDepth(1);
                if (view != null)
                    viewport.get(0).x(view.x()).y(height - view.y() - view.height()).width(view.width()).height(view.height());
                vkCmdSetViewport(cmd, 0, viewport);
                bound.view = view;
                if (FrameMetrics.DETAIL) FrameMetrics.stateCommands++;
            }
            if (first) {
                var scissor = VkRect2D.calloc(1, stack);
                scissor.get(0).extent().set(width, height);
                vkCmdSetScissor(cmd, 0, scissor);
                if (FrameMetrics.DETAIL) FrameMetrics.stateCommands++;
            }
            if (draw == null) {
                vkCmdDraw(cmd, 3, 1, 0, 0);
                return;
            }
            boolean indexed = draw.mesh().mode == org.lwjgl.opengl.GL11.GL_QUADS;
            if (FrameMetrics.DETAIL) FrameMetrics.requestedCommands += 5 + (indexed ? 1 : 0) + (draw.style().bias() ? 1 : 0);
            var constants = stack.malloc(PUSH_SIZE);
            draw.mvp().get(0, constants);
            draw.color().get(64, constants);
            float line = draw.lineWidth();
            constants.putFloat(80, draw.alpha()).putInt(84, draw.index()).putFloat(88, line / width)
                    .putFloat(92, line / height);
            if (draw.style().bias() && (bound.units != draw.units() || bound.factor != draw.factor())) {
                vkCmdSetDepthBias(cmd, draw.units(), 0, draw.factor());
                bound.units = draw.units();
                bound.factor = draw.factor();
                if (FrameMetrics.DETAIL) FrameMetrics.stateCommands++;
            }
            vkCmdPushConstants(cmd, layout, STAGES, 0, constants);
            if (bound.layout != layout || bound.texture != draw.descriptor()
                    || bound.lightmap != draw.lightmap() || bound.state != stateSet) {
                vkCmdBindDescriptorSets(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, layout, 0,
                        stack.longs(draw.descriptor(), draw.lightmap(), stateSet), null);
                bound.layout = layout;
                bound.texture = draw.descriptor();
                bound.lightmap = draw.lightmap();
                bound.state = stateSet;
                if (FrameMetrics.DETAIL) FrameMetrics.stateCommands++;
            }
            if (bound.buffer != buffer || bound.offset != offset) {
                vkCmdBindVertexBuffers(cmd, 0, stack.longs(buffer), stack.longs(offset));
                bound.buffer = buffer;
                bound.offset = offset;
                if (FrameMetrics.DETAIL) FrameMetrics.stateCommands++;
            }
            if (indexed) {
                if (bound.indices != indices) {
                    vkCmdBindIndexBuffer(cmd, indices, 0, VK_INDEX_TYPE_UINT32);
                    bound.indices = indices;
                    if (FrameMetrics.DETAIL) FrameMetrics.stateCommands++;
                }
                vkCmdDrawIndexed(cmd, draw.mesh().count / 4 * 6, 1, 0, 0, 0);
            } else vkCmdDraw(cmd, draw.mesh().count, 1, 0, 0);
        }
    }

    @Override public void close() {
        if (pipeline != 0) vkDestroyPipeline(device, pipeline, null);
        if (layout != 0) vkDestroyPipelineLayout(device, layout, null);
    }
}
