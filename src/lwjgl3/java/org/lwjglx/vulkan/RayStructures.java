package org.lwjglx.vulkan;

import org.lwjgl.vulkan.VkCommandBuffer;
import org.lwjglx.graphics.TerrainLightingScope.Instance;

import java.util.IdentityHashMap;
import java.util.List;

/** Immutable AS generations. Each of the two frame slots pins its TLAS and all referenced BLAS. */
final class RayStructures implements AutoCloseable {
    interface Resource {
        long handle();
        default void completed() {}
        void release();
    }

    interface Backend {
        Resource bottom(VkCommandBuffer cmd, float[] xyz) throws Throwable;
        Resource top(VkCommandBuffer cmd, List<Instance> parts, long[] handles) throws Throwable;
    }

    private record Generation(List<Instance> parts, Resource top) {}
    private final Generation[] slots = new Generation[2];
    private final IdentityHashMap<float[], Resource> bottoms = new IdentityHashMap<>();
    private final Backend backend;
    private int created, reused, retired, topCreated, topReused, peak, empty;

    RayStructures(Backend backend) { this.backend = backend; }

    /** Called only after the final consumer fence for this slot (including the Metal signal). */
    void completed(int slot) {
        var previous = slots[slot];
        if (previous == null) return;
        previous.top.completed();
        for (var part : previous.parts) bottoms.get(part.xyz()).completed();
    }

    long update(int slot, VkCommandBuffer cmd, List<Instance> parts) throws Throwable {
        var previous = slots[slot];
        var other = slots[1 - slot];
        var next = other != null && parts.equals(other.parts) ? other :
                previous != null && parts.equals(previous.parts) ? previous : null;
        if (parts.isEmpty()) {
            empty++;
        } else if (next == null) {
            long[] handles = new long[parts.size()];
            for (int i = 0; i < handles.length; i++) {
                var xyz = parts.get(i).xyz();
                var resource = bottoms.get(xyz);
                if (resource == null) {
                    resource = backend.bottom(cmd, xyz);
                    bottoms.put(xyz, resource);
                    created++;
                } else reused++;
                handles[i] = resource.handle();
            }
            next = new Generation(parts, backend.top(cmd, parts, handles));
            topCreated++;
        } else topReused++;
        slots[slot] = next;
        if (previous != null && previous != other && previous != next) previous.top.release();
        if (previous != next) {
            var keep = new IdentityHashMap<float[], Boolean>();
            for (var current : slots) if (current != null)
                for (var part : current.parts) keep.put(part.xyz(), true);
            bottoms.entrySet().removeIf(entry -> {
                if (keep.containsKey(entry.getKey())) return false;
                entry.getValue().release();
                retired++;
                return true;
            });
        }
        peak = Math.max(peak, bottoms.size());
        return next == null ? 0 : next.top.handle();
    }

    record Stats(int created, int reused, int retired, int peak, int topCreated, int topReused, int empty) {}

    Stats stats() { return new Stats(created, reused, retired, peak, topCreated, topReused, empty); }
    int live() { return bottoms.size(); }

    @Override public void close() {
        if (slots[0] != null) slots[0].top.release();
        if (slots[1] != null && slots[1] != slots[0]) slots[1].top.release();
        for (var resource : bottoms.values()) resource.release();
        bottoms.clear();
    }
}
