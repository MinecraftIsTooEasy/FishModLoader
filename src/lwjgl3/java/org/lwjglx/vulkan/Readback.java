package org.lwjglx.vulkan;

import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.util.vma.*;
import org.lwjgl.vulkan.*;

import static org.lwjgl.util.vma.Vma.*;
import static org.lwjgl.vulkan.VK14.*;
import static org.lwjglx.vulkan.VulkanContext.check;

/** Synchronous captures only. Ordinary frames never allocate or wait for a readback buffer. */
final class Readback implements AutoCloseable {
    private long allocator, buffer, allocation, mapped;
    private int width, height, size;
    private boolean bgra;
    VulkanRenderer.Capture result;

    void record(VulkanContext vk, VkCommandBuffer cmd, long image, int width, int height, int format) {
        this.width = width;
        this.height = height;
        this.bgra = format == VK_FORMAT_B8G8R8A8_UNORM || format == VK_FORMAT_B8G8R8A8_SRGB;
        size = Math.multiplyExact(Math.multiplyExact(width, height), 4);
        allocator = vk.allocator;
        try (var stack = MemoryStack.stackPush()) {
            var info = VkBufferCreateInfo.calloc(stack).sType$Default().size(size).usage(VK_BUFFER_USAGE_TRANSFER_DST_BIT);
            var request = VmaAllocationCreateInfo.calloc(stack).usage(VMA_MEMORY_USAGE_AUTO_PREFER_HOST)
                    .flags(VMA_ALLOCATION_CREATE_HOST_ACCESS_RANDOM_BIT | VMA_ALLOCATION_CREATE_MAPPED_BIT);
            var data = VmaAllocationInfo.calloc(stack);
            var out = stack.mallocLong(1);
            var pointer = stack.mallocPointer(1);
            check(vmaCreateBuffer(allocator, info, request, out, pointer, data), "Allocate readback buffer");
            buffer = out.get(0);
            allocation = pointer.get(0);
            mapped = data.pMappedData();
            if (mapped == 0) throw new IllegalStateException("Readback memory was not mapped");
            Frame.transition(cmd, image, VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
                    VK_PIPELINE_STAGE_2_COLOR_ATTACHMENT_OUTPUT_BIT, VK_ACCESS_2_COLOR_ATTACHMENT_WRITE_BIT,
                    VK_PIPELINE_STAGE_2_COPY_BIT, VK_ACCESS_2_TRANSFER_READ_BIT);
            var copy = VkBufferImageCopy.calloc(1, stack);
            copy.get(0).imageExtent().set(width, height, 1);
            copy.get(0).imageSubresource().aspectMask(VK_IMAGE_ASPECT_COLOR_BIT).layerCount(1);
            vkCmdCopyImageToBuffer(cmd, image, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, buffer, copy);
            var host = VkMemoryBarrier2.calloc(1, stack);
            host.get(0).sType$Default().srcStageMask(VK_PIPELINE_STAGE_2_COPY_BIT).srcAccessMask(VK_ACCESS_2_TRANSFER_WRITE_BIT)
                    .dstStageMask(VK_PIPELINE_STAGE_2_HOST_BIT).dstAccessMask(VK_ACCESS_2_HOST_READ_BIT);
            vkCmdPipelineBarrier2(cmd, VkDependencyInfo.calloc(stack).sType$Default().pMemoryBarriers(host));
        }
    }

    void copy() {
        vmaInvalidateAllocation(allocator, allocation, 0, size);
        byte[] bytes = new byte[size];
        MemoryUtil.memByteBuffer(mapped, size).get(bytes);
        result = new VulkanRenderer.Capture(width, height, bgra, bytes);
    }

    @Override public void close() {
        if (buffer != 0) vmaDestroyBuffer(allocator, buffer, allocation);
    }
}
