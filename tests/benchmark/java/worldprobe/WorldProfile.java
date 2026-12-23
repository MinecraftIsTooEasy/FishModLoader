package worldprobe;

import net.minecraft.EntityLivingBase;
import net.minecraft.EntityRenderer;
import org.lwjglx.graphics.FrameMetrics;
import org.lwjglx.opengl.Display;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.function.ToLongFunction;

/** Test mod only. Collect on the client thread, write after the last world has closed. */
public final class WorldProfile {
    public static final int WARMUP = 600;
    private static final String ROUTE = System.getProperty("probe.route", "static");
    private static int startTick = -1;
    private static double routeTick;
    private static final int FRAMES = Integer.getInteger("probe.frames", 180);
    private static final String ORDER = System.getProperty("probe.order", "legacy");
    private static final int RUNS = switch (ORDER) {
        case "legacy" -> 3;
        case "paired", "reverse" -> 2;
        case "capped", "bypass" -> 1;
        default -> throw new IllegalArgumentException("Unknown profile order " + ORDER);
    };
    private static final ThreadMXBean CPU = ManagementFactory.getThreadMXBean();
    private static final StringBuilder report = new StringBuilder();
    private static final List<Sample> samples = new ArrayList<>(RUNS * FRAMES);
    private static final List<Sample> trace = new ArrayList<>();
    private static final Map<Long, Long> latency = new HashMap<>();
    private static long loopStart;
    private static final Map<Long, Long> gpu = new HashMap<>();

    public static long tickStart, tickNanos, cameraStart, cameraNanos, chunkNanos;
    public static int chunkCalls, updated, backlog;
    private static long loop, priorFrame, priorSubmission, lastWall, lastCpu, peakHeap, peakVma, syncNanos;
    private static int fps, settle, syncCalls, skipped;
    private static boolean unpaced;
    private static Sample current;

    private static final String HEADER = "frame,wall_ns,thread_cpu_ns,gpu_ns,loop,scene_loop,submission,step,mode,group,"
            + "sync_ns,tick_ns,camera_ns,chunk_ns,chunk_calls,updated,backlog,chunk_record_ns,chunk_replay_ns,"
            + "records,replays,upload_ns,uploads,upload_bytes,fence_ns,acquire_ns,geometry_ns,record_ns,submit_ns,"
            + "present_ns,draws,vertex_snapshot_ns,vertex_bytes,texture_bytes,publication,draw_commands,batched_draws,"
            + "far_calls,eligible_calls,far_ns,eligible_ns,inspect_ns,interrupted,route_tick,"
            + "budget_ns,yielded,oldest_pending_ns,stopped,loop_to_publish_ns,dropped\n";

    private static final class Sample {
        final long frame = FrameMetrics.frame, submission = FrameMetrics.submission;
        final long wall, cpu, sync = syncNanos, chunks = chunkNanos;
        final long submit = FrameMetrics.submit, upload = FrameMetrics.upload, recording = FrameMetrics.listRecord;
        final int updates = updated, queued = backlog, calls = chunkCalls;
        final long[] stages = {loop, FrameMetrics.submittedScene, submission, 0};
        final long[] counters = {sync, tickNanos, cameraNanos, chunks, chunkCalls, updated, backlog,
                FrameMetrics.listRecord, FrameMetrics.listReplay, FrameMetrics.recordings, FrameMetrics.replays,
                FrameMetrics.upload, FrameMetrics.uploads, FrameMetrics.uploadedBytes, FrameMetrics.fence,
                FrameMetrics.acquire, FrameMetrics.geometry, FrameMetrics.record, FrameMetrics.submit,
                FrameMetrics.present, FrameMetrics.draws, FrameMetrics.vertexSnapshot,
                FrameMetrics.vertexBytes, FrameMetrics.textureBytes, FrameMetrics.publication,
                FrameMetrics.drawCommands, FrameMetrics.batchedDraws,
                MeshCoverage.selected, MeshCoverage.eligible, MeshCoverage.selectedNanos,
                MeshCoverage.eligibleNanos, MeshCoverage.inspectNanos};
        final double pathTick = routeTick;
        final long dropped = FrameMetrics.dropped;
        final long budget = ChunkBudget.limit, oldest = ChunkBudget.oldest;
        final boolean yielded = ChunkBudget.yielded, stopped = ChunkBudget.stopped && pathTick >= 0;
        final boolean bypass = unpaced;
        final boolean hidden = !Display.isVisible(), readback = FrameMetrics.readback, rebuild = FrameMetrics.rebuild;
        final boolean interrupted = readback || rebuild || hidden || frame != priorFrame + 1
                || submission != priorSubmission + 1 || FrameMetrics.sceneLoop != loop
                || FrameMetrics.submittedScene != loop - 1;
        int group;

        Sample(long wall, long cpu) { this.wall = wall; this.cpu = cpu; }
        long gpuTime() {
            long time = gpu.getOrDefault(submission, -1L);
            return time > 0 ? time : -1;
        }
        String mode() { return bypass ? "bypass" : "capped"; }

        void append(StringBuilder csv) {
            csv.append(frame).append(',').append(wall).append(',').append(cpu).append(',').append(gpuTime());
            for (long n : stages) csv.append(',').append(n);
            csv.append(',').append(mode()).append(',').append(group);
            for (long n : counters) csv.append(',').append(n);
            csv.append(',').append(interrupted ? 1 : 0).append(',').append(pathTick)
                    .append(',').append(budget).append(',').append(yielded ? 1 : 0)
                    .append(',').append(oldest).append(',').append(stopped ? 1 : 0)
                    .append(',').append(latency.getOrDefault(submission, -1L)).append(',').append(dropped).append('\n');
        }
    }

    static {
        FrameMetrics.publicationResult = latency::put;
        FrameMetrics.gpuResult = (id, nanos) -> gpu.put(id, nanos);
    }

    public static void begin() {
        loopStart = System.nanoTime();
        loop++;
        routeTick = -1;
        priorFrame = FrameMetrics.frame;
        priorSubmission = FrameMetrics.submission;
        FrameMetrics.beginLoop();
        MeshCoverage.reset();
        if (ChunkBudget.ENABLED) ChunkBudget.begin();
        tickNanos = cameraNanos = chunkNanos = syncNanos = 0;
        chunkCalls = updated = fps = syncCalls = 0;
        backlog = -1;
    }

    public static void camera() {
        FrameMetrics.sceneStart = loopStart;
        FrameMetrics.sceneLoop = loop;
        if (FrameMetrics.DETAIL) cameraStart = System.nanoTime();
    }

    /** Test-only camera. Use game ticks, not rendered frames, to set speed. Restore before the next tick. */
    public static void renderTerrain(EntityLivingBase view, EntityRenderer renderer, float partial) {
        if (startTick < 0) startTick = view.ticksExisted;
        routeTick = view.ticksExisted - startTick + partial;
        if (ChunkBudget.ENABLED) routeTick = ChunkBudget.cameraTick(routeTick, samples.size() == FRAMES);
        if (ShadowScene.ENABLED) {
            ShadowScene.render(view, renderer);
            return;
        }
        if (ROUTE.equals("player")) Scenario.movePlayer = true;
        if (ROUTE.equals("static") || ROUTE.equals("player")) {
            renderer.updateCameraAndRender(partial);
            return;
        }
        double x = view.posX, prevX = view.prevPosX, lastX = view.lastTickPosX;
        double y = view.posY, prevY = view.prevPosY, lastY = view.lastTickPosY;
        float yaw = view.rotationYaw, prevYaw = view.prevRotationYaw;
        float pitch = view.rotationPitch, prevPitch = view.prevRotationPitch;
        try {
            // 200 ticks per cycle. Travel spans four 16-block chunk boundaries at constant speed.
            double phase = (routeTick % 200) / 200;
            if (ROUTE.equals("travel")) {
                view.posX = view.prevPosX = view.lastTickPosX = x + 32 - 128 * Math.abs(phase - .5);
                view.posY = view.prevPosY = view.lastTickPosY = y + 32;
                view.rotationPitch = view.prevRotationPitch = 32;
            } else {
                view.rotationYaw = view.prevRotationYaw = (float) (yaw + phase * 360);
            }
            renderer.updateCameraAndRender(partial);
        } finally {
            view.posX = x; view.prevPosX = prevX; view.lastTickPosX = lastX;
            view.posY = y; view.prevPosY = prevY; view.lastTickPosY = lastY;
            view.rotationYaw = yaw; view.prevRotationYaw = prevYaw;
            view.rotationPitch = pitch; view.prevRotationPitch = prevPitch;
        }
    }

    public static void sync(int limit) {
        fps = limit;
        if (unpaced) return;
        syncCalls++;
        long start = System.nanoTime();
        Display.sync(limit);
        syncNanos += System.nanoTime() - start;
    }

    public static void frame() {
        long now = System.nanoTime();
        long thread = CPU.isCurrentThreadCpuTimeSupported() ? CPU.getCurrentThreadCpuTime() : -1;
        if (ChunkBudget.ENABLED) ChunkBudget.observe(now);
        if (lastWall != 0) {
            current = new Sample(now - lastWall, thread < 0 ? -1 : thread - lastCpu);
            trace.add(current);
        }
        lastWall = now;
        lastCpu = thread;
        var runtime = Runtime.getRuntime();
        peakHeap = Math.max(peakHeap, runtime.totalMemory() - runtime.freeMemory());
        peakVma = Math.max(peakVma, FrameMetrics.allocatedBytes);
    }

    public static void menu(int iteration) {
        if (iteration == 0) {
            line("%s %s / %s / %s / Java %s", System.getProperty("os.name"), System.getProperty("os.arch"),
                    Display.getAdapter(), Display.getVersion(), Runtime.version());
            String presentation = Display.isVulkan() ? "Vulkan present mode " + FrameMetrics.presentMode
                    : "GL swap interval " + (FrameMetrics.swapInterval == Integer.MIN_VALUE ? "unknown" : FrameMetrics.swapInterval);
            line("Framebuffer %dx%d, %s, order %s, detail %s", Display.getFramebufferWidth(),
                    Display.getFramebufferHeight(), presentation, ORDER, FrameMetrics.DETAIL);
            line("Cap %d, distance %d, VSync %s", Integer.getInteger("probe.cap", 120), net.minecraft.Minecraft.getMinecraft().gameSettings.getRenderDistance(), net.minecraft.Minecraft.getMinecraft().gameSettings.isVsyncEnabled());
            line("Route %s, terrain only true", ROUTE);
            line("Presenter %s", FrameMetrics.presenter);
            line("Display.create to first present %.2f ms", FrameMetrics.firstPresent / 1e6);
        }
        if (FrameMetrics.liveChunks != 0) throw new AssertionError("Retained chunk buffers " + FrameMetrics.liveChunks);
        if (peakVma > 0) line("Menu %d VMA %,d bytes / %d allocations", iteration,
                FrameMetrics.allocatedBytes, FrameMetrics.allocations);
    }

    public static boolean sample() {
        int group = samples.size() / FRAMES;
        if (group == RUNS) {
            unpaced = false;
            return ChunkBudget.ENABLED && ChunkBudget.recovering(current.wall, current.queued, current.interrupted);
        }
        boolean bypass = ORDER.equals("bypass") || (ORDER.equals("paired") && group == 1)
                || (ORDER.equals("reverse") && group == 0);
        if (unpaced != bypass) {
            unpaced = bypass;
            settle = 120;
            return true;
        }
        if (settle > 0) { settle--; return true; }
        if (current.interrupted || current.pathTick < 0) {
            if (++skipped > WARMUP) throw new AssertionError("Too many interrupted terrain frames");
            return true;
        }
        if (fps != Integer.getInteger("probe.cap", 120) || syncCalls != (bypass ? 0 : 1))
            throw new AssertionError("Unexpected frame pacing " + fps + " / calls " + syncCalls);
        current.group = group + 1;
        samples.add(current);
        return true;
    }

    private static void line(String format, Object... args) {
        report.append(String.format(Locale.ROOT, format, args)).append('\n');
    }

    private static String percentiles(List<Sample> batch, ToLongFunction<Sample> metric) {
        long[] a = batch.stream().mapToLong(metric).filter(t -> t >= 0).sorted().toArray();
        if (a.length == 0) return "n/a";
        return String.format(Locale.ROOT, "%.3f/%.3f/%.3f (n=%d)", a[(a.length-1)/2] / 1e6,
                a[(int)Math.ceil(.95*a.length)-1] / 1e6, a[(int)Math.ceil(.99*a.length)-1] / 1e6, a.length);
    }

    private static void write(String name, List<Sample> rows) throws Exception {
        var csv = new StringBuilder(HEADER);
        for (var s : rows) s.append(csv);
        Files.writeString(Path.of(name), csv);
    }

    // Use the first stretch of empty update queues as a proxy, not a claim about server loading.
    private static void reportQueue() {
        long elapsed = 0;
        int empty = 0;
        var end = samples.get(FRAMES - 1);
        for (var row : trace) {
            if (row.frame > end.frame) break;
            if (elapsed == 0 && row.calls == 0) continue;
            elapsed += row.wall;
            empty = row.queued == 0 ? empty + 1 : 0;
            if (empty == ChunkBudget.QUIET_FRAMES) {
                line("From first update loop through %d consecutive empty queues %.2f ms", ChunkBudget.QUIET_FRAMES, elapsed / 1e6);
                return;
            }
        }
        line("No sustained empty update queue");
    }

    public static void finish() throws Exception {
        if (peakVma > 0 && FrameMetrics.chunkUploads == 0) throw new AssertionError("No chunk uploads recorded");
        if (samples.size() != RUNS * FRAMES) throw new AssertionError("Incomplete frame sample");
        for (int i = 1; i < samples.size(); i++) {
            var previous = samples.get(i - 1);
            var next = samples.get(i);
            if (next.frame <= previous.frame || next.submission <= previous.submission)
                throw new AssertionError("Duplicate or out-of-order frame at sample " + i);
        }
        if (!ROUTE.equals("static") && samples.getLast().pathTick <= samples.getFirst().pathTick)
            throw new AssertionError("Camera route did not advance");
        line("Trace loops %d, readback %d, rebuild %d, hidden %d, rejected terrain samples %d",
                trace.size(), trace.stream().filter(s -> s.readback).count(), trace.stream().filter(s -> s.rebuild).count(),
                trace.stream().filter(s -> s.hidden).count(), skipped);
        if (FrameMetrics.DETAIL) reportQueue();
        if (ChunkBudget.ENABLED) {
            for (var sample : samples) {
                if (sample.stopped || sample.calls == 0 || (sample.yielded &&
                        (sample.budget <= 0 || sample.chunks < sample.budget || sample.queued <= 0)))
                    throw new AssertionError("Invalid chunk budget sample at frame " + sample.frame);
            }
            line("%s", ChunkBudget.report(samples.stream().anyMatch(s -> s.budget > 0)));
            line("Budget yields %d, oldest pending %s, peak age %.2f ms",
                    samples.stream().filter(s -> s.yielded).count(), percentiles(samples, s -> s.oldest),
                    samples.stream().mapToLong(s -> s.oldest).max().orElseThrow() / 1e6);
        }
        line("Terrain after %d frames, P50/P95/P99 in ms", WARMUP);
        for (int i = 0; i < RUNS; i++) {
            var batch = samples.subList(i * FRAMES, (i + 1) * FRAMES);
            var times = batch.stream().mapToLong(s -> s.wall).sorted().toArray();
            double slow = Arrays.stream(times, FRAMES - (int)Math.ceil(FRAMES * .01), FRAMES).average().orElseThrow();
            line("Run %d %s wall %s CPU %s GPU %s 1%% low %.2f FPS", i + 1, batch.getFirst().mode(),
                    percentiles(batch, s -> s.wall), percentiles(batch, s -> s.cpu), percentiles(batch, Sample::gpuTime), 1e9 / slow);
            line("Loop to publish %s, drops %d", percentiles(batch, s -> latency.getOrDefault(s.submission, -1L)), batch.getLast().dropped - batch.getFirst().dropped);
            line("Sync %s, chunk updates %s, >16.67 ms %.2f%%, >33.33 ms %.2f%%",
                    percentiles(batch, s -> s.sync), FrameMetrics.DETAIL ? percentiles(batch, s -> s.chunks) : "n/a",
                    100.0 * Arrays.stream(times).filter(t -> t > 16_666_666).count() / FRAMES,
                    100.0 * Arrays.stream(times).filter(t -> t > 33_333_333).count() / FRAMES);
            if (FrameMetrics.DETAIL) {
                if (batch.stream().noneMatch(s -> s.calls > 0)) throw new AssertionError("No chunk update probe");
                var tail = batch.stream().sorted(Comparator.comparingLong((Sample s) -> s.wall).reversed())
                        .limit((long)Math.ceil(FRAMES * .05)).toList();
                line("Updates %d (%.2f/s), peak queued %d, slowest 5%% chunk time %s",
                        batch.stream().mapToInt(s -> s.updates).sum(),
                        1e9 * batch.stream().mapToLong(s -> s.updates).sum() / Arrays.stream(times).sum(),
                        batch.stream().mapToInt(s -> s.queued).max().orElseThrow(), percentiles(tail, s -> s.chunks));
                if (Display.isVulkan()) {
                    line("Queue submit %s", percentiles(batch, s -> s.submit));
                    line("Slowest 5%% chunk recording %s, upload %s, queue submit %s",
                            percentiles(tail, s -> s.recording), percentiles(tail, s -> s.upload), percentiles(tail, s -> s.submit));
                }
            }
        }
        if (MeshTrial.ENABLED) line("%s", MeshTrial.finish());
        if (FrameMetrics.shadowDispatches > 0)
            line("Shadow dispatches %d, history eligible %d, native sun %d, native water %d, native GI %d", FrameMetrics.shadowDispatches,
                    FrameMetrics.shadowHistoryFrames, FrameMetrics.nativeSunDispatches,
                    FrameMetrics.nativeWaterFrames, FrameMetrics.nativeBounceFrames);
        line("Production terrain calls %d, yields %d", FrameMetrics.terrainCalls, FrameMetrics.terrainYields);
        if (Display.isVulkan() && Boolean.getBoolean("fish.vulkan.terrainBudget")
                && FrameMetrics.terrainCalls == 0) throw new AssertionError("Terrain budget did not run");
        line("Peak sampled heap %,d bytes", peakHeap);
        if (peakVma > 0) line("Peak sampled VMA %,d bytes, chunk mesh uploads %d (%,d bytes), pipelines %d (%.2f ms)",
                peakVma, FrameMetrics.chunkUploads, FrameMetrics.chunkBytes, FrameMetrics.pipelines, FrameMetrics.pipelineNanos / 1e6);
        System.out.print(report);
        write("frames.csv", samples);
        write("trace.csv", trace);
        Files.writeString(Path.of("profile.txt"), report);
        if (ChunkBudget.ENABLED && !ChunkBudget.settled() && Boolean.getBoolean("probe.requireRecovery"))
            throw new AssertionError("Chunk queue did not settle after travel, see trace.csv");
    }
}
