package org.lwjglx.vulkan;

import static org.lwjgl.opengl.GL15.GL_ARRAY_BUFFER;
import static org.lwjgl.opengl.GL15.GL_ELEMENT_ARRAY_BUFFER;

/** RIC allocates a mip chain before stitching any sprites and draws terrain from two buffers. */
public final class TerrainProbe {
    public static void verify() {
        var atlas = new LegacyTextures.MipChain(512, 512);
        for (int i = 1; i <= 4; i++) atlas.define(i, 512 >> i, 512 >> i);
        if (atlas.lastUploaded() != -1) throw new AssertionError("Sampling an empty atlas");
        for (int i = 0; i <= 4; i++) {
            int size = 32 >> i;
            atlas.checkRegion(i, size, 0, size, size);
            atlas.markUploaded(i);
            if (atlas.lastUploaded() != i) throw new AssertionError("Missing mip " + i);
        }
        atlas.define(2, 128, 128);
        if (atlas.lastUploaded() != 1) throw new AssertionError("Sampling a redefined mip");
        atlas.markUploaded(2);
        if (atlas.lastUploaded() != 4) throw new AssertionError("Lost higher mips");
        reject(() -> atlas.checkRegion(4, 32, 0, 1, 1));
        reject(() -> atlas.checkRegion(5, 0, 0, 1, 1));
        reject(() -> atlas.define(1, 512, 256));
        var strip = new LegacyTextures.MipChain(1, 9);
        strip.define(3, 1, 1);
        strip.checkRegion(3, 0, 0, 1, 1);
        reject(() -> strip.define(4, 1, 1));

        var arrays = new VertexArrays();
        try (var buffers = new LegacyBuffers()) {
            buffers.bind(arrays, GL_ARRAY_BUFFER, buffers.generate());
            buffers.bind(arrays, GL_ELEMENT_ARRAY_BUFFER, buffers.generate());
            var terrain = arrays.copy();
            buffers.bind(terrain, GL_ARRAY_BUFFER, buffers.generate());
            terrain.positionId = terrain.pointer(32, 0, 0, true);
            if (terrain.positionId != terrain.vertexBuffer || terrain.positionId == arrays.vertexBuffer
                    || terrain.indexBuffer != arrays.indexBuffer || arrays.positionId != 0)
                throw new AssertionError("Client vertex state leaked between draws");
        }
    }

    private static void reject(Runnable invalid) {
        try { invalid.run(); }
        catch (IllegalArgumentException expected) { return; }
        throw new AssertionError("Accepted invalid mip level or region");
    }
}
