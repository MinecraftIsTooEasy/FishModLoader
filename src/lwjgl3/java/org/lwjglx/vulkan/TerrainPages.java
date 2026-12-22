package org.lwjglx.vulkan;

import java.util.ArrayList;
import java.util.TreeMap;

import static org.lwjgl.vulkan.VK14.VK_BUFFER_USAGE_VERTEX_BUFFER_BIT;

/** Render-thread suballocation. Released spans re-enter this allocator only after frame retirement. */
final class TerrainPages {
    private static final int SIZE = 8 << 20;
    private final ArrayList<Page> pages = new ArrayList<>();

    final class Page {
        final UploadBuffer buffer;
        final TreeMap<Integer, Integer> free = new TreeMap<>();

        Page(VulkanContext vk) {
            buffer = new UploadBuffer(vk, SIZE, VK_BUFFER_USAGE_VERTEX_BUFFER_BIT);
            free.put(0, SIZE);
        }

        int reserve(int bytes) {
            var region = free.firstEntry();
            while (region != null && region.getValue() < bytes) region = free.higherEntry(region.getKey());
            if (region == null) return -1;
            int offset = region.getKey();
            int remaining = free.remove(offset) - bytes;
            if (remaining > 0) free.put(offset + bytes, remaining);
            return offset;
        }

        void release(int offset, int bytes) {
            var previous = free.lowerEntry(offset);
            if (previous != null && previous.getKey() + previous.getValue() == offset) {
                offset = previous.getKey();
                bytes += free.remove(offset);
            }
            Integer next = free.remove(offset + bytes);
            if (next != null) bytes += next;
            if (bytes == SIZE) {
                pages.remove(this);
                buffer.close();
            } else free.put(offset, bytes);
        }
    }

    boolean upload(VulkanContext vk, LegacyScene.Mesh mesh) {
        int bytes = mesh.dynamic.length;
        // Avoid sharing a non-coherent atom between host writes and GPU reads.
        int alignment = vk.vertexAlignment;
        if (bytes > SIZE || alignment > SIZE) return false;
        int reserved = (bytes + alignment - 1) & -alignment;
        int offset = -1;
        Page page = null;
        for (var entry : pages) {
            offset = entry.reserve(reserved);
            if (offset >= 0) {
                page = entry;
                break;
            }
        }
        if (page == null) {
            if (pages.size() >= 32) return false;
            page = new Page(vk);
            pages.add(page);
            offset = page.reserve(reserved);
        }
        mesh.fixed = page.buffer;
        mesh.page = page;
        mesh.offset = offset;
        mesh.reserved = reserved;
        page.buffer.data.put(offset, mesh.dynamic, 0, bytes);
        org.lwjgl.util.vma.Vma.vmaFlushAllocation(vk.allocator, page.buffer.allocation, offset, bytes);
        return true;
    }
}
