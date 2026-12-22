package org.lwjglx.vulkan;

import org.lwjgl.system.MemoryStack;
import org.lwjgl.util.vma.VmaAllocationCreateInfo;
import org.lwjgl.vulkan.*;

import static org.lwjgl.util.vma.Vma.*;
import static org.lwjgl.vulkan.VK14.*;
import static org.lwjglx.vulkan.VulkanContext.check;

/** Owned by a frame slot, reused only after its fence. */
final class DepthTarget {
    static final int FORMAT = VK_FORMAT_D32_SFLOAT;
    private long image, allocation;
    long view;

    void begin(VulkanContext vk, VkCommandBuffer cmd, int width, int height, boolean load) {
        try (var stack = MemoryStack.stackPush()) {
            if (image == 0) {
                var info = VkImageCreateInfo.calloc(stack).sType$Default().imageType(VK_IMAGE_TYPE_2D)
                        .format(FORMAT).mipLevels(1).arrayLayers(1).samples(VK_SAMPLE_COUNT_1_BIT)
                        .usage(VK_IMAGE_USAGE_DEPTH_STENCIL_ATTACHMENT_BIT);
                info.extent().set(width, height, 1);
                var request = VmaAllocationCreateInfo.calloc(stack).usage(VMA_MEMORY_USAGE_AUTO_PREFER_DEVICE);
                var out = stack.mallocLong(1);
                var pointer = stack.mallocPointer(1);
                check(vmaCreateImage(vk.allocator, info, request, out, pointer, null), "Allocate depth buffer");
                image = out.get(0);
                allocation = pointer.get(0);
                var descriptor = VkImageViewCreateInfo.calloc(stack).sType$Default().image(image)
                        .viewType(VK_IMAGE_VIEW_TYPE_2D).format(FORMAT);
                descriptor.subresourceRange().aspectMask(VK_IMAGE_ASPECT_DEPTH_BIT).levelCount(1).layerCount(1);
                check(vkCreateImageView(vk.device, descriptor, null, out), "Create depth view");
                view = out.get(0);
            }
            int layout = VK_IMAGE_LAYOUT_DEPTH_STENCIL_ATTACHMENT_OPTIMAL;
            long stages = VK_PIPELINE_STAGE_2_EARLY_FRAGMENT_TESTS_BIT | VK_PIPELINE_STAGE_2_LATE_FRAGMENT_TESTS_BIT;
            var barrier = VkImageMemoryBarrier2.calloc(1, stack);
            barrier.get(0).sType$Default().image(image).oldLayout(load ? layout : VK_IMAGE_LAYOUT_UNDEFINED).newLayout(layout)
                    .srcQueueFamilyIndex(VK_QUEUE_FAMILY_IGNORED).dstQueueFamilyIndex(VK_QUEUE_FAMILY_IGNORED)
                    .srcStageMask(stages).srcAccessMask(VK_ACCESS_2_DEPTH_STENCIL_ATTACHMENT_WRITE_BIT)
                    .dstStageMask(stages).dstAccessMask(VK_ACCESS_2_DEPTH_STENCIL_ATTACHMENT_READ_BIT | VK_ACCESS_2_DEPTH_STENCIL_ATTACHMENT_WRITE_BIT)
                    .subresourceRange().aspectMask(VK_IMAGE_ASPECT_DEPTH_BIT).levelCount(1).layerCount(1);
            vkCmdPipelineBarrier2(cmd, VkDependencyInfo.calloc(stack).sType$Default().pImageMemoryBarriers(barrier));
        }
    }

    void close(VulkanContext vk) {
        if (view != 0) vkDestroyImageView(vk.device, view, null);
        if (image != 0) vmaDestroyImage(vk.allocator, image, allocation);
    }
}
