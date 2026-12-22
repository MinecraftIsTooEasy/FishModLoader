package org.lwjglx.vulkan;

import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.*;

import static org.lwjgl.vulkan.KHRSwapchain.VK_IMAGE_LAYOUT_PRESENT_SRC_KHR;
import static org.lwjgl.vulkan.VK14.*;
import static org.lwjglx.vulkan.VulkanContext.check;

/** Resources reused together after the graphics submission fence signals. */
final class Frame {
    final DepthTarget depth = new DepthTarget();
    final FrameGeometry geometry = new FrameGeometry();
    VkCommandBuffer cmd;
    long acquired;
    private long pool, fence;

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
            cmd = new VkCommandBuffer(pointer.get(0), vk.device);
            check(vkCreateSemaphore(vk.device, VkSemaphoreCreateInfo.calloc(stack).sType$Default(), null, out),
                    "Create acquisition semaphore");
            acquired = out.get(0);
            var info = VkFenceCreateInfo.calloc(stack).sType$Default().flags(VK_FENCE_CREATE_SIGNALED_BIT);
            check(vkCreateFence(vk.device, info, null, out), "Create frame fence");
            fence = out.get(0);
        }
    }

    void waitForCompletion(VulkanContext vk) {
        check(vkWaitForFences(vk.device, fence, true, -1L), "Wait for frame");
    }

    void begin(VulkanContext vk, long image) {
        try (var stack = MemoryStack.stackPush()) {
            check(vkResetCommandPool(vk.device, pool, 0), "Reset command pool");
            var begin = VkCommandBufferBeginInfo.calloc(stack).sType$Default().flags(VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT);
            check(vkBeginCommandBuffer(cmd, begin), "Begin frame");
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
                    .subresourceRange().aspectMask(VK_IMAGE_ASPECT_COLOR_BIT).levelCount(1).layerCount(1);
            vkCmdPipelineBarrier2(cmd, VkDependencyInfo.calloc(stack).sType$Default().pImageMemoryBarriers(barrier));
        }
    }

    void submit(VulkanContext vk, long image, long ready, boolean copied) {
        try (var stack = MemoryStack.stackPush()) {
            transition(cmd, image, copied ? VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL : VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL,
                    VK_IMAGE_LAYOUT_PRESENT_SRC_KHR,
                    copied ? VK_PIPELINE_STAGE_2_COPY_BIT : VK_PIPELINE_STAGE_2_COLOR_ATTACHMENT_OUTPUT_BIT,
                    copied ? VK_ACCESS_2_TRANSFER_READ_BIT : VK_ACCESS_2_COLOR_ATTACHMENT_WRITE_BIT, VK_PIPELINE_STAGE_2_NONE, 0);
            check(vkEndCommandBuffer(cmd), "End frame");
            var wait = VkSemaphoreSubmitInfo.calloc(1, stack);
            wait.get(0).sType$Default().semaphore(acquired).stageMask(VK_PIPELINE_STAGE_2_COLOR_ATTACHMENT_OUTPUT_BIT);
            var signal = VkSemaphoreSubmitInfo.calloc(1, stack);
            signal.get(0).sType$Default().semaphore(ready).stageMask(VK_PIPELINE_STAGE_2_ALL_COMMANDS_BIT);
            var commands = VkCommandBufferSubmitInfo.calloc(1, stack);
            commands.get(0).sType$Default().commandBuffer(cmd);
            var submit = VkSubmitInfo2.calloc(1, stack);
            submit.get(0).sType$Default().pWaitSemaphoreInfos(wait)
                    .pCommandBufferInfos(commands).pSignalSemaphoreInfos(signal);
            // Do not reset until acquire succeeded, otherwise OUT_OF_DATE would strand the fence.
            check(vkResetFences(vk.device, fence), "Reset frame fence");
            check(vkQueueSubmit2(vk.graphics, submit, fence), "Submit frame");
        }
    }

    void destroy(VulkanContext vk) {
        depth.close(vk);
        geometry.close();
        if (pool != 0) vkDestroyCommandPool(vk.device, pool, null);
        if (acquired != 0) vkDestroySemaphore(vk.device, acquired, null);
        if (fence != 0) vkDestroyFence(vk.device, fence, null);
    }
}
