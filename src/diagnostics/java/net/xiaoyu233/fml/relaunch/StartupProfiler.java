package net.xiaoyu233.fml.relaunch;

import org.moddedmite.fishloader.diagnostics.LoaderLog;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.LongAdder;

/** One launch per process. Stage boundaries run on the launch thread, class loads may be concurrent. */
public final class StartupProfiler {
    private static volatile StartupProfiler current;
    private final long start = System.nanoTime();
    private long last = start;
    private final Map<String, Long> stages = new LinkedHashMap<>();
    private final Map<String, Long> entries = new LinkedHashMap<>();
    private final LongAdder classes = new LongAdder();
    private final LongAdder transformations = new LongAdder();
    private final LongAdder transformTime = new LongAdder();
    private final LongAdder queries = new LongAdder();
    private final LongAdder queryTime = new LongAdder();
    private boolean mappingHit;
    private int nestedHits;
    private int nestedTotal;

    private StartupProfiler() {}

    static void begin() {
        // Preserve early boot and mapping times until the loader config becomes available.
        current = new StartupProfiler();
    }

    public static void configure(boolean enabled) {
        if (!Boolean.parseBoolean(System.getProperty("fishloader.profileStartup", Boolean.toString(enabled)))) {
            current = null;
        }
    }

    public static boolean active() { return current != null; }

    public static void mark(String stage) {
        var p = current;
        if (p == null) return;
        long now = System.nanoTime();
        p.stages.put(stage, now - p.last);
        p.last = now;
    }

    public static void mappingCache(boolean hit) {
        var p = current;
        if (p != null) p.mappingHit = hit;
    }

    public static void nestedCache(boolean hit) {
        var p = current;
        if (p == null) return;
        p.nestedTotal++;
        if (hit) p.nestedHits++;
    }

    public static void classDefined() {
        var p = current;
        if (p != null) p.classes.increment();
    }

    public static void transformed(long start) {
        var p = current;
        if (p == null) return;
        p.transformTime.add(System.nanoTime() - start);
        p.transformations.increment();
    }

    public static void resourceQuery(long start) {
        var p = current;
        if (p == null) return;
        p.queryTime.add(System.nanoTime() - start);
        p.queries.increment();
    }

    public static void entrypoint(String key, String modId, long start) {
        var p = current;
        if (p == null) return;
        long elapsed = System.nanoTime() - start;
        synchronized (p.entries) {
            p.entries.merge(key + "/" + modId, elapsed, Long::sum);
        }
    }

    static void finish(String outcome) {
        var p = current;
        if (p == null) return;
        current = null;
        StringBuilder report = new StringBuilder("Startup profile ").append(outcome)
                .append(" total=").append(ms(p.last - p.start))
                .append(" mappingCache=").append(p.mappingHit ? "hit" : "miss")
                .append(" nestedCacheHits=").append(p.nestedHits).append('/').append(p.nestedTotal);
        p.stages.forEach((key, time) -> report.append("\n  ").append(key).append('=').append(ms(time)));
        synchronized (p.entries) {
            p.entries.forEach((key, time) -> report.append("\n  entrypoint ").append(key).append('=').append(ms(time)));
        }
        report.append("\n  Knot classes=").append(p.classes.sum())
                .append(" Mixin calls=").append(p.transformations.sum())
                .append(" inclusive=").append(ms(p.transformTime.sum()))
                .append(" mod resource lookups=").append(p.queries.sum()).append(" time=").append(ms(p.queryTime.sum()));
        LoaderLog.LOGGER.info(report.toString());
    }

    private static String ms(long nanos) {
        return String.format(Locale.ROOT, "%.3f ms", nanos / 1_000_000.0);
    }
}
