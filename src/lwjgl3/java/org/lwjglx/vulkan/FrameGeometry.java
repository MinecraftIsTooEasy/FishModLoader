package org.lwjglx.vulkan;

import java.util.ArrayList;
import java.util.List;

import static org.lwjgl.vulkan.VK14.*;

/** Reuse mapped dynamic vertices and quad indices only after the owning frame fence. */
final class FrameGeometry implements AutoCloseable {
    private final List<Runnable> retired = new ArrayList<>();
    private UploadBuffer dynamic, indices, states;
    private LegacyTextures descriptors;
    long stateSet;

    void prepare(LegacyScene scene) {
        reclaim();
        retired.addAll(scene.retired);
        scene.retired.clear();
        scene.textures.staging.submitTo(retired);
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
        if (indices != null) indices.close();
        if (dynamic != null) dynamic.close();
        if (stateSet != 0) descriptors.freeState(stateSet);
        if (states != null) states.close();
    }
}
