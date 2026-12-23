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
    private final boolean batch;

    GraphicsPipeline(VulkanContext vk) { this.device = vk.device; this.batch = vk.maxBatch > 1; }

    static long shader(VkDevice device, String name) {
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

    enum Variant { BASE, GRID, DETAILED, WATER, WATER_POSITION, WATER_NATIVE, GBUFFER, COMPOSITE, BOUNCE }

    void create(int format, LegacyScene.Style style, LegacyTextures textures, Variant variant, long targetsLayout) {
        boolean additive = variant == Variant.BOUNCE;
        boolean composite = additive || variant == Variant.COMPOSITE;
        boolean deferred = variant == Variant.GBUFFER;
        boolean position = variant == Variant.WATER_POSITION;
        boolean reflection = variant == Variant.WATER_NATIVE;
        boolean grid = deferred || position || reflection || variant == Variant.WATER || variant == Variant.GRID || variant == Variant.DETAILED;
        long start = FrameMetrics.ENABLED ? System.nanoTime() : 0;
        long vert = 0, frag = 0;
        try (var stack = MemoryStack.stackPush()) {
            String name = composite ? "composite" : style == null ? "triangle" : grid ? "legacy-grid" : "legacy";
            vert = shader(device, name + (style != null && batch ? "-batch.vert.spv" : ".vert.spv"));
            frag = shader(device, switch (variant) {
                case BOUNCE -> "bounce.frag.spv";
                case COMPOSITE -> VulkanContext.QUALITY ? "composite-quality.frag.spv" : "composite.frag.spv";
                case WATER -> VulkanContext.QUALITY ? "legacy-water-quality.frag.spv" : "legacy-water.frag.spv";
                case WATER_POSITION -> "legacy-water-position.frag.spv";
                case WATER_NATIVE -> VulkanContext.MAC ? "legacy-water-metal.frag.spv" : "legacy-water-khr.frag.spv";
                case DETAILED -> "legacy-lighting.frag.spv";
                case GBUFFER -> "legacy-gbuffer.frag.spv";
                default -> name + ".frag.spv";
            });
            var stages = VkPipelineShaderStageCreateInfo.calloc(2, stack);
            var entry = stack.UTF8("main");
            stages.get(0).sType$Default().stage(VK_SHADER_STAGE_VERTEX_BIT).module(vert).pName(entry);
            stages.get(1).sType$Default().stage(VK_SHADER_STAGE_FRAGMENT_BIT).module(frag).pName(entry);

            var out = stack.mallocLong(1);
            var layoutInfo = VkPipelineLayoutCreateInfo.calloc(stack).sType$Default();
            var blend = VkPipelineColorBlendAttachmentState.calloc(deferred ? 4 : 1, stack);
            for (int i = 0; i < blend.capacity(); i++) blend.get(i).colorWriteMask(15);
            if (composite) {
                layoutInfo.pSetLayouts(stack.longs(textures.layout, textures.stateLayout, targetsLayout));
                blend.get(0).colorWriteMask(7).blendEnable(true).srcColorBlendFactor(VK_BLEND_FACTOR_ONE)
                        .dstColorBlendFactor(VK_BLEND_FACTOR_ONE).colorBlendOp(additive ? VK_BLEND_OP_ADD : VK_BLEND_OP_REVERSE_SUBTRACT);
            }
            var input = VkPipelineVertexInputStateCreateInfo.calloc(stack).sType$Default();
            if (style != null) {
                var constants = VkPushConstantRange.calloc(1, stack);
                constants.get(0).stageFlags(STAGES).size(PUSH_SIZE);
                layoutInfo.pPushConstantRanges(constants).pSetLayouts(reflection
                        ? stack.longs(textures.layout, textures.layout, textures.stateLayout, textures.stateLayout, targetsLayout)
                        : grid
                        ? stack.longs(textures.layout, textures.layout, textures.stateLayout, textures.stateLayout)
                        : stack.longs(textures.layout, textures.layout, textures.stateLayout));
                var factors = style.blend();
                blend.get(0).colorWriteMask(style.colorMask()).blendEnable(!factors.equals(LegacyScene.Blend.REPLACE))
                        .srcColorBlendFactor(factor(factors.source())).dstColorBlendFactor(factor(factors.destination()))
                        .srcAlphaBlendFactor(factor(factors.sourceAlpha())).dstAlphaBlendFactor(factor(factors.destinationAlpha()));
                // GuiTextField selects with blue OR_REVERSE. Blend white with 1 - dst,
                // then add back the blue and alpha channels. No optional logicOp feature needed.
                if (style.selection()) {
                    blend.get(0).blendEnable(true).srcColorBlendFactor(VK_BLEND_FACTOR_ONE_MINUS_DST_COLOR)
                            .dstColorBlendFactor(VK_BLEND_FACTOR_CONSTANT_COLOR)
                            .srcAlphaBlendFactor(VK_BLEND_FACTOR_ONE).dstAlphaBlendFactor(VK_BLEND_FACTOR_ZERO);
                }
                if (position) blend.get(0).colorWriteMask(15).blendEnable(false);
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
                            .depthAttachmentFormat(style == null || position ? VK_FORMAT_UNDEFINED : DepthTarget.FORMAT)
                            .pColorAttachmentFormats(deferred ? stack.ints(format, TerrainTargets.GEOMETRY,
                                    TerrainTargets.ENERGY, TerrainTargets.ENERGY) : stack.ints(format)))
                    .pVertexInputState(input)
                    .pInputAssemblyState(VkPipelineInputAssemblyStateCreateInfo.calloc(stack).sType$Default()
                            .primitiveRestartEnable(style != null && (style.topology() == VK_PRIMITIVE_TOPOLOGY_TRIANGLE_STRIP
                                    || style.topology() == VK_PRIMITIVE_TOPOLOGY_LINE_STRIP))
                            .topology(style == null ? VK_PRIMITIVE_TOPOLOGY_TRIANGLE_LIST : style.topology()))
                    .pViewportState(VkPipelineViewportStateCreateInfo.calloc(stack).sType$Default()
                            .viewportCount(1).scissorCount(1))
                    .pDepthStencilState(VkPipelineDepthStencilStateCreateInfo.calloc(stack).sType$Default()
                            .depthTestEnable(!position && style != null && style.depth() >= 0)
                            .depthWriteEnable(!position && style != null && style.writeDepth())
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

    static void begin(VkCommandBuffer cmd, long view, int width, int height, org.joml.Vector4f clear, boolean load, long depthView) {
        begin(cmd, view, width, height, clear, load, depthView, null);
    }

    static void begin(VkCommandBuffer cmd, long view, int width, int height, org.joml.Vector4f clear, boolean load,
                      long depthView, TerrainTargets targets) {
        try (var stack = MemoryStack.stackPush()) {
            var color = VkRenderingAttachmentInfo.calloc(targets == null ? 1 : 4, stack);
            if (targets != null) targets.attach(cmd, color);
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
            vkCmdBeginRendering(cmd, rendering);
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

    void bindReflection(VkCommandBuffer cmd, long set) {
        try (var stack = MemoryStack.stackPush()) {
            vkCmdBindDescriptorSets(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, layout, 4, stack.longs(set), null);
        }
    }

    void composite(VkCommandBuffer cmd, int width, int height, long set) {
        try (var stack = MemoryStack.stackPush()) {
            vkCmdBindDescriptorSets(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, layout, 2, stack.longs(set), null);
            draw(cmd, width, height, null, 0, 0, 0, 0, 0, 0, 1);
        }
    }

    void draw(VkCommandBuffer cmd, int width, int height, LegacyScene.Draw draw, long buffer, long offset,
              long indices, long stateSet, long gridSet, long commands, int count) {
        try (var stack = MemoryStack.stackPush()) {
            vkCmdBindPipeline(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, pipeline);
            var viewport = VkViewport.calloc(1, stack);
            viewport.get(0).width(width).height(height).maxDepth(1);
            if (draw != null && draw.view() != null) {
                var v = draw.view();
                if (v.width() <= 0 || v.height() <= 0) return;
                viewport.get(0).x(v.x()).y(height - v.y() - v.height()).width(v.width()).height(v.height());
            }
            vkCmdSetViewport(cmd, 0, viewport);
            var scissor = VkRect2D.calloc(1, stack);
            if (draw != null && draw.clip() != null) {
                var clip = draw.clip();
                int w = Math.min(clip.width(), width - clip.x());
                int h = Math.min(clip.height(), height - clip.y());
                if (w <= 0 || h <= 0) return;
                scissor.get(0).offset().set(clip.x(), clip.y());
                scissor.get(0).extent().set(w, h);
            } else scissor.get(0).extent().set(width, height);
            vkCmdSetScissor(cmd, 0, scissor);
            if (draw == null) {
                vkCmdDraw(cmd, 3, 1, 0, 0);
                return;
            }
            if (FrameMetrics.DETAIL) {
                FrameMetrics.drawCommands++;
                if (count > 1) FrameMetrics.batchedDraws += count;
            }
            var constants = stack.malloc(PUSH_SIZE);
            draw.mvp().get(0, constants);
            draw.color().get(64, constants);
            float line = draw.lineWidth();
            constants.putFloat(80, draw.alpha()).putInt(84, count > 1 ? 0 : draw.index()).putFloat(88, line / width)
                    .putFloat(92, line / height);
            if (draw.style().bias()) vkCmdSetDepthBias(cmd, draw.units(), 0, draw.factor());
            vkCmdPushConstants(cmd, layout, STAGES, 0, constants);
            vkCmdBindDescriptorSets(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, layout, 0, gridSet != 0
                    ? stack.longs(draw.descriptor(), draw.lightmap(), stateSet, gridSet)
                    : stack.longs(draw.descriptor(), draw.lightmap(), stateSet), null);
            vkCmdBindVertexBuffers(cmd, 0, stack.longs(buffer), stack.longs(offset));
            if (draw.mesh().indices != null) {
                vkCmdBindIndexBuffer(cmd, draw.mesh().indices.buffer, draw.mesh().indexOffset, VK_INDEX_TYPE_UINT32);
                vkCmdDrawIndexed(cmd, draw.mesh().count, 1, 0, 0, 0);
            } else if (draw.mesh().mode == org.lwjgl.opengl.GL11.GL_QUADS) {
                vkCmdBindIndexBuffer(cmd, indices, 0, VK_INDEX_TYPE_UINT32);
                if (count > 1) vkCmdDrawIndexedIndirect(cmd, commands, (long) draw.index() * FrameGeometry.COMMAND_BYTES,
                        count, FrameGeometry.COMMAND_BYTES);
                else vkCmdDrawIndexed(cmd, draw.mesh().count / 4 * 6, 1, 0, 0, 0);
            } else vkCmdDraw(cmd, draw.mesh().count, 1, 0, 0);
        }
    }

    @Override public void close() {
        if (pipeline != 0) vkDestroyPipeline(device, pipeline, null);
        if (layout != 0) vkDestroyPipelineLayout(device, layout, null);
    }
}
