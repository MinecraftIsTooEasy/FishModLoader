package org.lwjglx.vulkan;

import java.util.ArrayList;
import java.util.List;

import static org.lwjgl.vulkan.VK14.*;

/** Reuse mapped dynamic vertices and quad indices only after the owning frame fence. */
final class FrameGeometry implements AutoCloseable {
    private final List<Runnable> retired = new ArrayList<>();
    private UploadBuffer dynamic, indices, states, indirect;
    private int[] groups = new int[0];
    private LegacyTextures descriptors;
    long stateSet;

    static final int COMMAND_BYTES = 20; // VkDrawIndexedIndirectCommand
    int group(int index) { return groups[index]; }
    long commands() { return indirect.buffer; }

    private static boolean opaque(LegacyScene.Draw draw) {
        var style = draw.style();
        return draw.mesh().page != null && style.writeDepth() && !style.bias() && !style.selection()
                && style.blend().equals(LegacyScene.Blend.REPLACE)
                && draw.lineWidth() == 0;
    }

    private static boolean compatible(LegacyScene.Draw first, LegacyScene.Draw next) {
        return first.terrainPass() == next.terrainPass()
                && next.mesh().page == first.mesh().page && first.style().equals(next.style())
                && first.descriptor() == next.descriptor() && first.lightmap() == next.lightmap()
                && first.color().equals(next.color()) && first.alpha() == next.alpha()
                && next.lineWidth() == 0 && java.util.Objects.equals(first.view(), next.view())
                && java.util.Objects.equals(first.clip(), next.clip());
    }

    private void batch(LegacyScene scene) {
        int count = scene.draws.size();
        if (groups.length < count) groups = new int[Math.max(1024, count * 2)];
        int end = 0;
        for (int i = 0; i < count;) {
            var first = scene.draws.get(i);
            int j = i + 1;
            if (opaque(first)) {
                while (j < count && j - i < scene.vk.maxBatch && !scene.depthClears.get(j)
                        && !scene.transfers.containsKey(j) && compatible(first, scene.draws.get(j))) j++;
            }
            groups[i] = j - i;
            if (j > i + 1) {
                if (indirect == null || indirect.data.capacity() < count * COMMAND_BYTES) {
                    var next = new UploadBuffer(scene.vk, groups.length * COMMAND_BYTES, VK_BUFFER_USAGE_INDIRECT_BUFFER_BIT);
                    if (indirect != null) indirect.close();
                    indirect = next;
                }
                for (int k = i; k < j; k++) {
                    var mesh = scene.draws.get(k).mesh();
                    indirect.data.position(k * COMMAND_BYTES).putInt(mesh.count / 4 * 6).putInt(1)
                            .putInt(0).putInt(mesh.offset / VertexArrays.STRIDE).putInt(k);
                }
                end = j;
            }
            i = j;
        }
        if (end > 0) indirect.flush(end * COMMAND_BYTES);
    }

    void prepare(LegacyScene scene) {
        reclaim();
        if (scene.pages != null) batch(scene);
        retired.addAll(scene.retired);
        scene.retired.clear();
        int size = scene.uniforms.position();
        if (size > 0) {
            descriptors = scene.textures;
            if (states == null || states.data.capacity() < size) {
                var next = new UploadBuffer(scene.vk, scene.uniforms.capacity(), VK_BUFFER_USAGE_STORAGE_BUFFER_BIT);
                if (states != null) states.close();
                states = next;
                stateSet = descriptors.stateDescriptor(stateSet, states);
            }
            states.data.clear().put(scene.uniforms.duplicate().flip());
            states.flush(size);
        }
        int total = 0, quads = 0;
        for (var draw : scene.draws) {
            var mesh = draw.mesh();
            if (mesh.dynamic != null) total = Math.addExact(total, mesh.dynamic.length);
            if (mesh.mode == org.lwjgl.opengl.GL11.GL_QUADS) quads = Math.max(quads, mesh.count / 4);
        }
        if (total > 0) {
            if (dynamic == null || dynamic.data.capacity() < total) {
                var next = new UploadBuffer(scene.vk, Math.max(total, 65536), VK_BUFFER_USAGE_VERTEX_BUFFER_BIT);
                if (dynamic != null) dynamic.close();
                dynamic = next;
            }
            dynamic.data.clear();
            for (var draw : scene.draws) if (draw.mesh().dynamic != null) dynamic.data.put(draw.mesh().dynamic);
            dynamic.flush(total);
        }
        int bytes = Math.multiplyExact(quads, 24);
        if (bytes > 0 && (indices == null || indices.data.capacity() < bytes)) {
            var next = new UploadBuffer(scene.vk, bytes, VK_BUFFER_USAGE_INDEX_BUFFER_BIT);
            if (indices != null) indices.close();
            indices = next;
            var data = indices.data.asIntBuffer();
            for (int i = 0; i < quads * 4; i += 4)
                data.put(i).put(i + 1).put(i + 2).put(i + 2).put(i + 3).put(i);
            indices.flush(bytes);
        }
    }

    long dynamic() { return dynamic.buffer; }
    long indices() { return indices == null ? 0 : indices.buffer; }

    private void reclaim() {
        retired.forEach(Runnable::run);
        retired.clear();
    }

    @Override public void close() {
        reclaim();
        if (indirect != null) indirect.close();
        if (indices != null) indices.close();
        if (dynamic != null) dynamic.close();
        if (stateSet != 0) descriptors.freeState(stateSet);
        if (states != null) states.close();
    }
}
