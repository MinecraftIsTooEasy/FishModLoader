package org.lwjglx.vulkan;

import org.lwjglx.graphics.FrameMetrics;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

import static org.lwjgl.vulkan.VK14.VK_BUFFER_USAGE_TRANSFER_SRC_BIT;

/** Collect BGRA writes before acquire. Each page belongs to one submission until its fence signals. */
final class TextureStaging implements AutoCloseable {
    private static final int PAGE_BYTES = 32 * 1024;
    // Two in-flight frames plus the pending scene. Do not retain large resource reloads.
    private static final int MAX_IDLE = 3;
    private final ArrayDeque<UploadBuffer> idle = new ArrayDeque<>();
    private final List<UploadBuffer> pending = new ArrayList<>();
    private UploadBuffer current;

    UploadBuffer reserve(VulkanContext vk, int bytes) {
        boolean pooled = !FrameMetrics.DEDICATED_STAGING && bytes <= PAGE_BYTES;
        if (pooled && current != null && current.data.remaining() >= bytes) return current;
        UploadBuffer page = pooled ? idle.pollFirst() : null;
        if (page == null) {
            page = new UploadBuffer(vk, pooled ? PAGE_BYTES : bytes, VK_BUFFER_USAGE_TRANSFER_SRC_BIT);
            if (FrameMetrics.DETAIL) FrameMetrics.stagingAllocations++;
        }
        pending.add(page);
        if (pooled) current = page;
        return page;
    }

    // Only hand off after acquire succeeds. Suspended presentation keeps the original slices intact.
    void submitTo(List<Runnable> retired) {
        if (pending.isEmpty()) return;
        long start = FrameMetrics.DETAIL ? System.nanoTime() : 0;
        for (var page : pending) page.flush(page.data.position());
        for (var page : pending) retired.add(() -> recycle(page));
        if (FrameMetrics.DETAIL) {
            FrameMetrics.stagingFlushes += pending.size();
            FrameMetrics.stagingNanos += System.nanoTime() - start;
        }
        pending.clear();
        current = null;
    }

    private void recycle(UploadBuffer page) {
        long start = FrameMetrics.DETAIL ? System.nanoTime() : 0;
        if (!FrameMetrics.DEDICATED_STAGING && page.data.capacity() == PAGE_BYTES && idle.size() < MAX_IDLE) {
            page.data.clear();
            idle.addLast(page);
        } else page.close();
        if (FrameMetrics.DETAIL) FrameMetrics.stagingNanos += System.nanoTime() - start;
    }

    @Override public void close() {
        pending.forEach(UploadBuffer::close);
        idle.forEach(UploadBuffer::close);
    }
}
