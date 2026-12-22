package worldprobe;

import org.lwjglx.graphics.FrameMetrics;
import org.lwjglx.opengl.Display;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.function.ToLongFunction;

/** Isolated world test only. No per-frame file I/O or GPU waits. */
public final class WorldProfile {
    public static final int WARMUP = 600;
    private static final int FRAMES = 180, RUNS = 3;
    private static final ThreadMXBean CPU = ManagementFactory.getThreadMXBean();
    private static final StringBuilder report = new StringBuilder();
    private static final List<Sample> samples = new ArrayList<>();
    private static final Map<Long, Long> gpu = new HashMap<>();
    private static long wall, cpu, lastWall, lastCpu, peakHeap, peakVma;
    private record Sample(long id, long wall, long cpu) {
        long gpuTime() { return gpu.getOrDefault(id, -1L); }
    }

    static {
        FrameMetrics.gpuResult = (id, nanos) -> gpu.put(id, nanos);
    }

    public static void frame() {
        long now = System.nanoTime();
        long thread = CPU.isCurrentThreadCpuTimeSupported() ? CPU.getCurrentThreadCpuTime() : -1;
        wall = now - lastWall;
        cpu = thread - lastCpu;
        lastWall = now;
        lastCpu = thread;
        var runtime = Runtime.getRuntime();
        peakHeap = Math.max(peakHeap, runtime.totalMemory() - runtime.freeMemory());
        peakVma = Math.max(peakVma, FrameMetrics.allocatedBytes);
    }

    public static void menu(int iteration) {
        if (iteration == 0) {
            line("%s %s / %s / %s %s / Java %s", System.getProperty("os.name"), System.getProperty("os.arch"),
                    Display.getAdapter(), Display.getVersion(), Display.getWidth() + "x" + Display.getHeight(), Runtime.version());
            line("Display.create to first present %.2f ms", FrameMetrics.firstPresent / 1e6);
        }
        if (FrameMetrics.liveChunks != 0) throw new AssertionError("Retained chunk buffers " + FrameMetrics.liveChunks);
        if (peakVma > 0) line("Menu %d VMA %,d bytes / %d allocations", iteration,
                FrameMetrics.allocatedBytes, FrameMetrics.allocations);
    }

    public static boolean sample() {
        if (samples.size() == RUNS * FRAMES) return false;
        samples.add(new Sample(FrameMetrics.frame - 1, wall, cpu));
        return true;
    }

    private static void line(String format, Object... args) {
        report.append(String.format(Locale.ROOT, format, args)).append('\n');
    }

    private static String percentiles(List<Sample> batch, ToLongFunction<Sample> metric) {
        long[] a = batch.stream().mapToLong(metric).filter(t -> t > 0).sorted().toArray();
        if (a.length == 0) return "n/a";
        return String.format(Locale.ROOT, "%.3f/%.3f/%.3f (n=%d)", a[(a.length-1)/2] / 1e6,
                a[(int)Math.ceil(.95*a.length)-1] / 1e6, a[(int)Math.ceil(.99*a.length)-1] / 1e6, a.length);
    }

    public static void finish() throws Exception {
        if (peakVma > 0 && FrameMetrics.chunkUploads == 0) throw new AssertionError("No chunk uploads recorded");
        if (samples.size() != RUNS * FRAMES) throw new AssertionError("Incomplete frame sample");
        var csv = new StringBuilder("frame,wall_ns,thread_cpu_ns,gpu_ns\n");
        for (var s : samples) csv.append(s.id).append(',').append(s.wall).append(',').append(s.cpu)
                .append(',').append(s.gpuTime()).append('\n');
        line("Terrain after %d frames, P50/P95/P99 in ms", WARMUP);
        for (int i = 0; i < RUNS; i++) {
            var batch = samples.subList(i * FRAMES, (i + 1) * FRAMES);
            var times = batch.stream().mapToLong(Sample::wall).sorted().toArray();
            double slow = Arrays.stream(times, FRAMES - (int)Math.ceil(FRAMES * .01), FRAMES).average().orElseThrow();
            line("Run %d wall %s CPU %s GPU %s 1%% low %.2f FPS", i + 1, percentiles(batch, Sample::wall),
                    percentiles(batch, Sample::cpu), percentiles(batch, Sample::gpuTime), 1e9 / slow);
        }
        line("Peak sampled heap %,d bytes", peakHeap);
        if (peakVma > 0) line("Peak sampled VMA %,d bytes, chunk mesh uploads %d (%,d bytes), pipelines %d (%.2f ms)",
                peakVma, FrameMetrics.chunkUploads, FrameMetrics.chunkBytes, FrameMetrics.pipelines, FrameMetrics.pipelineNanos / 1e6);
        System.out.print(report);
        Files.writeString(Path.of("frames.csv"), csv);
        Files.writeString(Path.of("profile.txt"), report);
    }
}
