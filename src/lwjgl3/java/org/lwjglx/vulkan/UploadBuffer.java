package org.lwjglx.vulkan;

import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.util.vma.*;
import org.lwjgl.vulkan.VkBufferCreateInfo;

import java.nio.ByteBuffer;

import static org.lwjgl.util.vma.Vma.*;
import static org.lwjglx.vulkan.VulkanContext.check;

/** Host-writable VMA allocation. The owning frame or display list controls reuse. */
final class UploadBuffer implements AutoCloseable {
    final long allocator, buffer, allocation;
    final ByteBuffer data;

    UploadBuffer(VulkanContext vk, int capacity, int usage) {
        allocator = vk.allocator;
        try (var stack = MemoryStack.stackPush()) {
            var info = VkBufferCreateInfo.calloc(stack).sType$Default().size(capacity).usage(usage);
            var request = VmaAllocationCreateInfo.calloc(stack).usage(VMA_MEMORY_USAGE_AUTO)
                    .flags(VMA_ALLOCATION_CREATE_HOST_ACCESS_SEQUENTIAL_WRITE_BIT | VMA_ALLOCATION_CREATE_MAPPED_BIT);
            var mapping = VmaAllocationInfo.calloc(stack);
            var out = stack.mallocLong(1);
            var pointer = stack.mallocPointer(1);
            check(vmaCreateBuffer(allocator, info, request, out, pointer, mapping), "Allocate upload buffer");
            buffer = out.get(0);
            allocation = pointer.get(0);
            if (mapping.pMappedData() == 0) {
                close();
                throw new IllegalStateException("Upload buffer is not mapped");
            }
            data = MemoryUtil.memByteBuffer(mapping.pMappedData(), capacity);
        }
    }

    void flush(int bytes) {
        flush(0, bytes);
    }

    void flush(int offset, int bytes) {
        if (bytes > 0) vmaFlushAllocation(allocator, allocation, offset, bytes);
    }

    @Override public void close() {
        vmaDestroyBuffer(allocator, buffer, allocation);
    }
}
