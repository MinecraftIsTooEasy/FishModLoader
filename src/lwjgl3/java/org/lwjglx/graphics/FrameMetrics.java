package org.lwjglx.graphics;

import java.util.function.BiConsumer;

/** Optional counters on the render thread. GPU durations arrive after their submission frame. */
public final class FrameMetrics {
    private FrameMetrics() {}
    public static final boolean ENABLED = Boolean.getBoolean("fish.profile");
    public static long started, firstPresent, frame, chunkBytes, chunkUploads, pipelineNanos, pipelines;
    public static long allocatedBytes, allocations, liveChunks;
    public static BiConsumer<Long, Long> gpuResult = (id, nanos) -> {};

    public static void presented() {
        if (firstPresent == 0) firstPresent = System.nanoTime() - started;
        frame++;
    }
}
