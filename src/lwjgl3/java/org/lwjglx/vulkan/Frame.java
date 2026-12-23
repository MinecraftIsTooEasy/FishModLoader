package org.lwjglx.vulkan;

import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.*;
import org.lwjglx.graphics.FrameMetrics;

import static org.lwjgl.vulkan.KHRSwapchain.VK_IMAGE_LAYOUT_PRESENT_SRC_KHR;
import static org.lwjgl.vulkan.VK14.*;
import static org.lwjglx.vulkan.VulkanContext.check;

/** Resources reused together after the graphics submission fence signals. */
final class Frame {
    final ColorTarget color = new ColorTarget();
    final DepthTarget depth = new DepthTarget();
    final FrameGeometry geometry = new FrameGeometry();
    private TerrainLightingBuffer lighting;
    VkCommandBuffer cmd;
    private VkCommandBuffer first, continuation;
    private long externalWait, externalValue;
    long acquired;
    long fence;
    private long pool, queries;
    private long submitted = -1;

    long prepareLighting(LegacyScene scene) {
        if (scene.gridPass == 0) {
            if (lighting != null) {
                lighting.close();
                lighting = null;
            }
            return 0;
        }
        try {
            if (lighting != null && lighting.size != scene.grid.bufferSize()) {
                lighting.close();
                lighting = null;
            }
            if (lighting == null) lighting = new TerrainLightingBuffer(scene);
            lighting.sync(scene.grid);
            return lighting.descriptor;
        } catch (IllegalStateException failure) {
            if (failure instanceof VulkanContext.DeviceLost) throw failure;
            scene.disableGrid(failure.getMessage());
            return 0;
        }
    }

    void create(VulkanContext vk) {
        try (var stack = MemoryStack.stackPush()) {
            var out = stack.mallocLong(1);
            var poolInfo = VkCommandPoolCreateInfo.calloc(stack).sType$Default().queueFamilyIndex(vk.graphicsFamily);
            check(vkCreateCommandPool(vk.device, poolInfo, null, out), "Create command pool");
            pool = out.get(0);
            var allocate = VkCommandBufferAllocateInfo.calloc(stack).sType$Default().commandPool(pool)
                    .level(VK_COMMAND_BUFFER_LEVEL_PRIMARY).commandBufferCount(1);
            var pointer = stack.mallocPointer(1);
            check(vkAllocateCommandBuffers(vk.device, allocate, pointer), "Allocate command buffer");
            first = cmd = new VkCommandBuffer(pointer.get(0), vk.device);
            check(vkCreateSemaphore(vk.device, VkSemaphoreCreateInfo.calloc(stack).sType$Default(), null, out),
                    "Create acquisition semaphore");
            acquired = out.get(0);
            var info = VkFenceCreateInfo.calloc(stack).sType$Default().flags(VK_FENCE_CREATE_SIGNALED_BIT);
            check(vkCreateFence(vk.device, info, null, out), "Create frame fence");
            fence = out.get(0);
            if (FrameMetrics.ENABLED && vk.timestampMask != 0) {
                var timestamps = VkQueryPoolCreateInfo.calloc(stack).sType$Default()
                        .queryType(VK_QUERY_TYPE_TIMESTAMP).queryCount(2);
                check(vkCreateQueryPool(vk.device, timestamps, null, out), "Create timestamp pool");
                queries = out.get(0);
            }
        }
    }

    void waitForCompletion(VulkanContext vk) {
        check(vkWaitForFences(vk.device, fence, true, -1L), "Wait for frame");
        if (submitted >= 0) {
            try (var stack = MemoryStack.stackPush()) {
                var times = stack.mallocLong(2);
                check(vkGetQueryPoolResults(vk.device, queries, 0, 2, times, Long.BYTES, VK_QUERY_RESULT_64_BIT),
                        "Read completed timestamps");
                long ticks = (times.get(1) - times.get(0)) & vk.timestampMask;
                FrameMetrics.gpuResult.accept(submitted, Math.round(ticks * vk.timestampPeriod));
                submitted = -1;
            }
        }
    }

    void begin(VulkanContext vk, long image) {
        try (var stack = MemoryStack.stackPush()) {
            cmd = first;
            externalWait = 0;
            check(vkResetCommandPool(vk.device, pool, 0), "Reset command pool");
            var begin = VkCommandBufferBeginInfo.calloc(stack).sType$Default().flags(VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT);
            check(vkBeginCommandBuffer(cmd, begin), "Begin frame");
            if (queries != 0) {
                vkCmdResetQueryPool(cmd, queries, 0, 2);
                vkCmdWriteTimestamp2(cmd, VK_PIPELINE_STAGE_2_TOP_OF_PIPE_BIT, queries, 0);
            }
            transition(cmd, image, VK_IMAGE_LAYOUT_UNDEFINED, VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL,
                    VK_PIPELINE_STAGE_2_COLOR_ATTACHMENT_OUTPUT_BIT, 0,
                    VK_PIPELINE_STAGE_2_COLOR_ATTACHMENT_OUTPUT_BIT, VK_ACCESS_2_COLOR_ATTACHMENT_WRITE_BIT);
        }
    }

    static void transition(VkCommandBuffer cmd, long image, int from, int to,
                           long srcStage, long srcAccess, long dstStage, long dstAccess) {
        try (var stack = MemoryStack.stackPush()) {
            var barrier = VkImageMemoryBarrier2.calloc(1, stack);
            barrier.get(0).sType$Default().image(image).oldLayout(from).newLayout(to)
                    .srcQueueFamilyIndex(VK_QUEUE_FAMILY_IGNORED).dstQueueFamilyIndex(VK_QUEUE_FAMILY_IGNORED)
                    .srcStageMask(srcStage).srcAccessMask(srcAccess).dstStageMask(dstStage).dstAccessMask(dstAccess)
                    .subresourceRange().aspectMask(VK_IMAGE_ASPECT_COLOR_BIT).levelCount(VK_REMAINING_MIP_LEVELS).layerCount(1);
            vkCmdPipelineBarrier2(cmd, VkDependencyInfo.calloc(stack).sType$Default().pImageMemoryBarriers(barrier));
        }
    }

    /** Submit the G-buffer, then resume recording into the same frame slot. Only the final submit owns the fence. */
    void split(VulkanContext vk, boolean acquiredImage, long timeline, long value) {
        try (var stack = MemoryStack.stackPush()) {
            if (continuation == null) {
                var allocate = VkCommandBufferAllocateInfo.calloc(stack).sType$Default().commandPool(pool)
                        .level(VK_COMMAND_BUFFER_LEVEL_PRIMARY).commandBufferCount(1);
                var pointer = stack.mallocPointer(1);
                check(vkAllocateCommandBuffers(vk.device, allocate, pointer), "Allocate shadow continuation");
                continuation = new VkCommandBuffer(pointer.get(0), vk.device);
            }
            check(vkBeginCommandBuffer(continuation, VkCommandBufferBeginInfo.calloc(stack).sType$Default()
                    .flags(VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT)), "Begin shadow continuation");
            check(vkEndCommandBuffer(cmd), "Finish terrain for Metal");
            var commands = VkCommandBufferSubmitInfo.calloc(1, stack);
            commands.get(0).sType$Default().commandBuffer(cmd);
            var signal = VkSemaphoreSubmitInfo.calloc(1, stack);
            signal.get(0).sType$Default().semaphore(timeline).value(value).stageMask(VK_PIPELINE_STAGE_2_ALL_COMMANDS_BIT);
            var submit = VkSubmitInfo2.calloc(1, stack);
            submit.get(0).sType$Default().pCommandBufferInfos(commands).pSignalSemaphoreInfos(signal);
            if (acquiredImage) {
                var wait = VkSemaphoreSubmitInfo.calloc(1, stack);
                wait.get(0).sType$Default().semaphore(acquired).stageMask(VK_PIPELINE_STAGE_2_ALL_COMMANDS_BIT);
                submit.get(0).pWaitSemaphoreInfos(wait);
            }
            check(vkQueueSubmit2(vk.graphics, submit, 0), "Submit terrain for Metal");
            cmd = continuation;
            externalWait = timeline;
            externalValue = value;
        }
    }

    // Only wait on the Metal signal once dispatch succeeds. Otherwise the regular DDA waits on the prefix.
    void metalSubmitted() { externalValue++; }

    void submit(VulkanContext vk, long image, long ready, boolean copied, boolean offscreen) {
        try (var stack = MemoryStack.stackPush()) {
            if (ready != 0 && offscreen) {
                transition(cmd, image, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, VK_IMAGE_LAYOUT_PRESENT_SRC_KHR,
                        VK_PIPELINE_STAGE_2_COPY_BIT, VK_ACCESS_2_TRANSFER_WRITE_BIT, VK_PIPELINE_STAGE_2_NONE, 0);
            } else if (ready != 0) transition(cmd, image, copied ? VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL : VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL,
                    VK_IMAGE_LAYOUT_PRESENT_SRC_KHR,
                    copied ? VK_PIPELINE_STAGE_2_COPY_BIT : VK_PIPELINE_STAGE_2_COLOR_ATTACHMENT_OUTPUT_BIT,
                    copied ? VK_ACCESS_2_TRANSFER_READ_BIT : VK_ACCESS_2_COLOR_ATTACHMENT_WRITE_BIT, VK_PIPELINE_STAGE_2_NONE, 0);
            if (queries != 0) vkCmdWriteTimestamp2(cmd, VK_PIPELINE_STAGE_2_BOTTOM_OF_PIPE_BIT, queries, 1);
            check(vkEndCommandBuffer(cmd), "End frame");
            var commands = VkCommandBufferSubmitInfo.calloc(1, stack);
            commands.get(0).sType$Default().commandBuffer(cmd);
            var submit = VkSubmitInfo2.calloc(1, stack);
            submit.get(0).sType$Default().pCommandBufferInfos(commands);
            if (ready != 0 || externalWait != 0) {
                var wait = VkSemaphoreSubmitInfo.calloc(1, stack);
                if (externalWait != 0) wait.get(0).sType$Default().semaphore(externalWait).value(externalValue)
                        .stageMask(VK_PIPELINE_STAGE_2_ALL_COMMANDS_BIT);
                else wait.get(0).sType$Default().semaphore(acquired).stageMask(offscreen
                        ? VK_PIPELINE_STAGE_2_COPY_BIT : VK_PIPELINE_STAGE_2_COLOR_ATTACHMENT_OUTPUT_BIT);
                submit.get(0).pWaitSemaphoreInfos(wait);
            }
            if (ready != 0) {
                var signal = VkSemaphoreSubmitInfo.calloc(1, stack);
                signal.get(0).sType$Default().semaphore(ready).stageMask(VK_PIPELINE_STAGE_2_ALL_COMMANDS_BIT);
                submit.get(0).pSignalSemaphoreInfos(signal);
            }
            // Do not reset until acquire succeeded, otherwise OUT_OF_DATE would strand the fence.
            check(vkResetFences(vk.device, fence), "Reset frame fence");
            long start = FrameMetrics.DETAIL ? System.nanoTime() : 0;
            check(vkQueueSubmit2(vk.graphics, submit, fence), "Submit frame");
            if (FrameMetrics.DETAIL) FrameMetrics.submit += System.nanoTime() - start;
            if (FrameMetrics.ENABLED) {
                long id = FrameMetrics.submitted();
                if (queries != 0) submitted = id;
            }
        }
    }

    void destroy(VulkanContext vk) {
        color.close(vk);
        depth.close(vk);
        geometry.close();
        if (lighting != null) lighting.close();
        if (queries != 0) vkDestroyQueryPool(vk.device, queries, null);
        if (pool != 0) vkDestroyCommandPool(vk.device, pool, null);
        if (acquired != 0) vkDestroySemaphore(vk.device, acquired, null);
        if (fence != 0) vkDestroyFence(vk.device, fence, null);
    }
}
