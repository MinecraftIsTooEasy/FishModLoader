package worldprobe;

import net.minecraft.WorldRenderer;

import java.util.IdentityHashMap;
import java.util.List;

/** Isolated terrain experiment. A zero budget runs the identical observer with vanilla scheduling. */
public final class ChunkBudget {
    private static final int MICROS = Integer.getInteger("probe.chunkBudgetUs", -1);
    public static final boolean ENABLED = MICROS >= 0;
    private static final long BASE = MICROS * 1000L;
    private static final boolean FINISH_TAIL = Boolean.getBoolean("probe.chunkTail");
    // Compare the same 100 ms at 60 and 120 Hz. Periodic game ticks dirty the queue again.
    static final int QUIET_FRAMES = Integer.getInteger("probe.cap", 120) / 10;
    private static final int TIMEOUT = 600;

    // WorldRenderer objects are recycled when the camera crosses a chunk boundary.
    private record Pending(int x, int y, int z, long since) {
        boolean matches(WorldRenderer r) {
            return x == r.posXPlus && y == r.posYPlus && z == r.posZPlus;
        }
    }

    private static IdentityHashMap<WorldRenderer, Pending> pending = new IdentityHashMap<>();
    private static IdentityHashMap<WorldRenderer, Pending> next = new IdentityHashMap<>();
    private static List<WorldRenderer> queue;
    static long oldest, limit;
    static boolean yielded, stopped;
    private static int stopTick = -1, quiet, recoveryFrames, initialQuiet;
    private static long recoveryNanos;
    private static int firstEmpty;
    private static long drainNanos;
    static boolean settled() { return quiet >= QUIET_FRAMES; }

    private ChunkBudget() {}

    static void begin() {
        queue = null;
        yielded = false;
        // Leave the initial build alone. Boost the next frame if work survives four or eight 120 Hz frames.
        limit = 0;
        if (BASE > 0 && initialQuiet >= QUIET_FRAMES) {
            limit = BASE;
            if (oldest >= 33_333_333L) limit += 2_000_000L;
            if (oldest >= 66_666_666L) limit += 2_000_000L;
        }
    }

    public static boolean afterBatch(List<WorldRenderer> remaining, boolean forced, boolean done) {
        queue = remaining;
        if (limit == 0 || forced || done || remaining.isEmpty()) return false;
        // Small leftovers are often the only work before the next tick. Let them finish within a bounded extension.
        if (FINISH_TAIL && remaining.size() <= 8) limit = Math.max(limit, BASE + 3_000_000L);
        if (WorldProfile.chunkNanos < limit) return false;
        yielded = true;
        return true;
    }

    // Scan only once per loop, outside the timed updateRenderers calls.
    static void observe(long now) {
        oldest = 0;
        if (initialQuiet < QUIET_FRAMES)
            initialQuiet = queue != null && queue.isEmpty() ? initialQuiet + 1 : 0;
        if (queue == null) {
            pending.clear();
            return;
        }
        for (int i = 0; i < queue.size(); i++) {
            var r = queue.get(i);
            if (r == null) continue;
            var task = pending.get(r);
            if (task == null || !task.matches(r)) task = new Pending(r.posXPlus, r.posYPlus, r.posZPlus, now);
            oldest = Math.max(oldest, now - task.since);
            next.put(r, task);
        }
        pending.clear();
        var swap = pending;
        pending = next;
        next = swap;
        queue = null;
    }

    // Always finish at +32, even when one run completes its samples before the opposite turn.
    static double cameraTick(double tick, boolean sampled) {
        if (!sampled) return tick;
        if (stopTick < 0) stopTick = (int) Math.floor((tick + 100) / 200) * 200 + 100;
        stopped = tick >= stopTick;
        return Math.min(tick, stopTick);
    }

    static boolean recovering(long wall, int backlog, boolean interrupted) {
        if (!stopped) return true;
        recoveryNanos += wall;
        quiet = !interrupted && backlog == 0 ? quiet + 1 : 0;
        recoveryFrames++;
        if (firstEmpty == 0 && quiet != 0) {
            firstEmpty = recoveryFrames;
            drainNanos = recoveryNanos;
        }
        if (recoveryFrames >= TIMEOUT) return false;
        return quiet < QUIET_FRAMES;
    }

    static String report(boolean activated) {
        if (BASE > 0 && !activated) throw new AssertionError("Budget never activated during terrain sampling");
        if (!settled()) return "No sustained recovery in " + recoveryFrames + " frames. First empty queue at frame "
                + firstEmpty + " (" + drainNanos / 1e6 + " ms)";
        return String.format(java.util.Locale.ROOT,
                "Chunk budget %d us, finish tail %s, stopped at tick %d, recovery to %d empty frames %.2f ms (%d frames)",
                MICROS, FINISH_TAIL, stopTick, QUIET_FRAMES, recoveryNanos / 1e6, recoveryFrames);
    }
}
