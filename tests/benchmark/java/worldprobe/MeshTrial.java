package worldprobe;

import net.minecraft.Chunk;
import net.minecraft.EntityLivingBase;
import net.minecraft.RenderSorter;
import net.minecraft.WorldRenderer;

import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.concurrent.*;

/** Disposable test mod only. Measure a lower bound before attempting textured, lit meshing. */
public final class MeshTrial {
    public static final boolean ENABLED = Boolean.getBoolean("probe.meshCoverage");
    private static final int LIMIT = 4;
    private static final ThreadPoolExecutor workers = new ThreadPoolExecutor(2, 2, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(2), Thread.ofPlatform().daemon().name("mesh-trial-", 0).factory());
    private static final IdentityHashMap<WorldRenderer, Task> tasks = new IdentityHashMap<>();
    private record Task(int x, int y, int z, int[] snapshot, Future<Integer> result) {}
    private static int requests, ready, changed, dropped, late, failed, expired;
    private static long captureNanos, validateNanos, credit;

    private MeshTrial() {}

    // Only immutable packed values cross this boundary. Even counting faces ignores AO, UVs and upload.
    private static int faces(int[] voxels) {
        int faces = 0;
        for (int y = 2; y < 18; y++) for (int z = 2; z < 18; z++) for (int x = 2; x < 18; x++) {
            int i = (y * 20 + z) * 20 + x;
            if ((voxels[i] & 4095) == 0) continue;
            for (int d = 1; d <= 400; d *= 20) {
                if ((voxels[i - d] & 4095) == 0) faces++;
                if ((voxels[i + d] & 4095) == 0) faces++;
            }
        }
        return faces;
    }

    private static int[] snapshot(WorldRenderer section) {
        if (section.posYPlus < 10 || section.posYPlus > 246) return null;
        int[] data = new int[8000];
        for (int z = 0; z < 20; z++) for (int x = 0; x < 20; x++) {
            int wx = section.posXPlus - 10 + x, wz = section.posZPlus - 10 + z;
            Chunk chunk = section.worldObj.getChunkFromBlockCoordsIfItExists(wx, wz);
            if (chunk == null || !chunk.isChunkLoaded) return null;
            int cx = wx & 15, cz = wz & 15;
            int biome = chunk.getBiomeArray()[cz * 16 + cx] & 255;
            for (int y = 0; y < 20; y++) {
                int wy = section.posYPlus - 10 + y;
                data[(y * 20 + z) * 20 + x] = chunk.getBlockID(cx, wy, cz)
                        | chunk.getBlockMetadata(cx, wy, cz) << 12 | chunk.getSavedBlocklightValue(cx, wy, cz) << 16
                        | chunk.getSavedSkylightValue(cx, wy, cz) << 20 | biome << 24;
            }
        }
        return data;
    }

    public static void offer(List<WorldRenderer> queue, EntityLivingBase viewer) {
        if (queue.isEmpty() && tasks.isEmpty()) return;
        long start = System.nanoTime();
        int size = tasks.size();
        tasks.keySet().removeIf(r -> !r.needsUpdate || r.worldObj != viewer.worldObj || !queue.contains(r));
        expired += size - tasks.size();
        if (tasks.size() < LIMIT) {
            var sorter = new RenderSorter(viewer);
            // Leave the current batch synchronous. Speculate two selections ahead so
            // the worker can run while the original render thread is occupied.
            WorldRenderer first = null, second = null, candidate = null;
            for (var r : queue) {
                if (r == null || !r.needsUpdate || r.distanceToEntitySquared(viewer) <= 256) continue;
                if (first == null || sorter.doCompare(first, r) <= 0) {
                    candidate = second;
                    second = first;
                    first = r;
                } else if (second == null || sorter.doCompare(second, r) <= 0) {
                    candidate = second;
                    second = r;
                } else if (candidate == null || sorter.doCompare(candidate, r) <= 0) candidate = r;
            }
            if (candidate != null && !tasks.containsKey(candidate) && MeshCoverage.couldBuild(candidate)) {
                int[] data = snapshot(candidate);
                if (data != null) {
                    try {
                        var result = workers.submit(() -> faces(data));
                        tasks.put(candidate, new Task(candidate.posXPlus, candidate.posYPlus, candidate.posZPlus, data, result));
                        requests++;
                    } catch (RejectedExecutionException busy) {
                        dropped++;
                    }
                }
            }
        }
        captureNanos += System.nanoTime() - start;
    }

    public static boolean selected(WorldRenderer section) {
        var task = tasks.remove(section);
        if (task == null) return false;
        if (!task.result.isDone()) {
            late++;
            return false;
        }
        if (task.result.state() != Future.State.SUCCESS) {
            failed++;
            return false;
        }
        long start = System.nanoTime();
        boolean same = task.x == section.posXPlus && task.y == section.posYPlus && task.z == section.posZPlus
                && Arrays.equals(task.snapshot, snapshot(section));
        validateNanos += System.nanoTime() - start;
        if (same) ready++;
        else changed++;
        return same;
    }

    public static void saved(long nanos) { credit += nanos; }

    static String finish() {
        expired += tasks.size();
        tasks.clear();
        workers.shutdownNow();
        return String.format(java.util.Locale.ROOT,
                "Mesh trial requests %d, ready %d, changed %d, late %d, dropped %d, failed %d, expired %d, capture %.3f ms, recheck %.3f ms, maximum credit %.3f ms",
                requests, ready, changed, late, dropped, failed, expired, captureNanos / 1e6, validateNanos / 1e6, credit / 1e6);
    }
}
