package org.lwjglx.graphics;

import java.util.function.BiConsumer;

/** Optional counters on the render thread. GPU durations arrive after their submission frame. */
public final class FrameMetrics {
    private FrameMetrics() {}
    public static final boolean ENABLED = Boolean.getBoolean("fish.profile");
    public static final boolean DETAIL = ENABLED && !Boolean.getBoolean("fish.profile.minimal");
    public static long started, firstPresent, frame, chunkBytes, chunkUploads, pipelineNanos, pipelines;
    public static long allocatedBytes, allocations, liveChunks;
    public static BiConsumer<Long, Long> gpuResult = (id, nanos) -> {};

    // A game loop normally presents the previous camera pass before building the next one.
    // GPU timestamps are keyed by submission, including submissions made for readback.
    public static long drawCommands, batchedDraws;
    public static long terrainCalls, terrainYields;
    public static long shadowDispatches, shadowHistoryFrames, nativeSunDispatches, nativeWaterFrames, nativeBounceFrames;
    public static String presenter = "direct";
    public static long sceneStart, dropped;
    public static BiConsumer<Long, Long> publicationResult = (id, nanos) -> {};

    public static void published(long start, long id) {
        publication++;
        if (start != 0) publicationResult.accept(id, System.nanoTime() - start);
    }

    public static long publication, submission, sceneLoop, submittedScene;
    public static int presentMode = -1, swapInterval = Integer.MIN_VALUE;
    public static long fence, acquire, geometry, record, submit, present;
    public static long listRecord, listReplay, upload, uploadedBytes, uploads, replays, recordings, draws;
    public static long vertexSnapshot, vertexBytes, textureBytes;
    public static boolean readback, rebuild;

    public static void beginLoop() {
        fence = acquire = geometry = record = submit = present = 0;
        listRecord = listReplay = upload = uploadedBytes = uploads = replays = recordings = draws = 0;
        drawCommands = batchedDraws = 0;
        vertexSnapshot = vertexBytes = textureBytes = 0;
        readback = rebuild = false;
    }

    public static long submitted() {
        submittedScene = sceneLoop;
        return ++submission;
    }

    public static void presented() {
        if (firstPresent == 0) firstPresent = System.nanoTime() - started;
        frame++;
    }
}
