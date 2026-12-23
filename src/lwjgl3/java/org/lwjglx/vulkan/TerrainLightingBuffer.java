package org.lwjglx.vulkan;

import java.util.Arrays;

import static org.lwjgl.vulkan.VK14.VK_BUFFER_USAGE_STORAGE_BUFFER_BIT;
import static org.lwjglx.vulkan.TerrainLightingData.*;

/** Per-frame mapped copy. Never share a dirty bit or a descriptor between in-flight frames. */
final class TerrainLightingBuffer implements AutoCloseable {
    private final long[] versions = new long[SLOTS];
    private final LegacyTextures textures;
    private final UploadBuffer buffer;
    final long descriptor;
    final int size;
    private long sessionId;

    TerrainLightingBuffer(LegacyScene scene) {
        textures = scene.textures;
        size = scene.grid.bufferSize();
        buffer = new UploadBuffer(scene.vk, size, VK_BUFFER_USAGE_STORAGE_BUFFER_BIT);
        try {
            descriptor = textures.stateDescriptor(0, buffer);
        } catch (Throwable failure) {
            buffer.close();
            throw failure;
        }
    }

    void sync(TerrainLightingData source) {
        if (sessionId != source.sessionId) {
            Arrays.fill(versions, -1);
            sessionId = source.sessionId;
        }
        source.header(buffer.data);
        buffer.flush(source.headerSize);
        if (source.reflections) {
            buffer.data.asFloatBuffer().put(source.bytes / 4, source.palette, 0, source.palette.length);
            buffer.flush(source.bytes, PALETTE_BYTES);
        }
        var target = buffer.data.asIntBuffer();
        for (int slot = 0; slot < SLOTS;) {
            if (versions[slot] == source.versions[slot]) {
                slot++;
                continue;
            }
            int first = slot++;
            while (slot < SLOTS && versions[slot] != source.versions[slot]) slot++;
            int offset = source.headerSize / 4 + first * source.stride;
            int count = (slot - first) * source.stride;
            target.put(offset, source.pages, first * source.stride, count);
            buffer.flush(offset * 4, count * 4);
            System.arraycopy(source.versions, first, versions, first, slot - first);
        }
    }

    @Override public void close() {
        textures.freeState(descriptor);
        buffer.close();
    }
}
