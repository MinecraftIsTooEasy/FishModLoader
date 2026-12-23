package org.lwjglx.vulkan;

import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.*;
import org.lwjglx.graphics.TerrainLightingScope.Instance;

import java.lang.foreign.*;
import java.lang.invoke.MethodHandle;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static java.lang.foreign.ValueLayout.*;
import static org.lwjgl.vulkan.EXTMetalObjects.*;
import static org.lwjgl.vulkan.VK14.*;
import static org.lwjglx.vulkan.VulkanContext.check;

/** Metal compute queue shared by both frame slots. The timeline alternates Vulkan and Metal signals within each slot. */
final class MetalRayScene implements RayStructures.Backend, AutoCloseable {
    // Objective-C classes stay loaded for the life of the process, including swapchain rebuilds.
    private static final Map<Path, SymbolLookup> LIBRARIES = new HashMap<>();

    private static synchronized SymbolLookup library(Path path) {
        return LIBRARIES.computeIfAbsent(path.toAbsolutePath().normalize(), p -> SymbolLookup.libraryLookup(p, Arena.global()));
    }

    private final MethodHandle trace, destroy, buildBottom, buildTop, release;
    private final MemorySegment scene;
    private final VkDevice device;

    MetalRayScene(VkDevice device, Path path, String msl) throws Throwable {
        this.device = device;
        var lib = library(path);
        var linker = Linker.nativeLinker();
        var create = linker.downcallHandle(lib.findOrThrow("createScene"), FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS));
        buildBottom = linker.downcallHandle(lib.findOrThrow("buildBottom"), FunctionDescriptor.of(
                ADDRESS, ADDRESS, ADDRESS, JAVA_INT));
        buildTop = linker.downcallHandle(lib.findOrThrow("buildTop"), FunctionDescriptor.of(
                ADDRESS, ADDRESS, ADDRESS, ADDRESS, JAVA_INT));
        release = linker.downcallHandle(lib.findOrThrow("releaseStructure"), FunctionDescriptor.ofVoid(ADDRESS));
        trace = linker.downcallHandle(lib.findOrThrow("traceScene"), FunctionDescriptor.of(
                JAVA_INT, ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS, JAVA_LONG, JAVA_INT, JAVA_INT, JAVA_FLOAT, JAVA_FLOAT, JAVA_FLOAT,
                ADDRESS, ADDRESS, JAVA_FLOAT, JAVA_FLOAT, JAVA_FLOAT));
        destroy = linker.downcallHandle(lib.findOrThrow("destroyScene"), FunctionDescriptor.of(JAVA_INT, ADDRESS));
        try (var stack = MemoryStack.stackPush(); var arena = Arena.ofConfined()) {
            var gpu = VkExportMetalDeviceInfoEXT.calloc(stack).sType$Default();
            vkExportMetalObjectsEXT(device, VkExportMetalObjectsInfoEXT.calloc(stack).sType$Default().pNext(gpu));
            var source = arena.allocateFrom(msl);
            scene = (MemorySegment) create.invokeExact(require(gpu.mtlDevice(), "MTLDevice"), source);
            require(scene.address(), "Metal ray scene");
        }
    }

    static long exportTexture(MemoryStack stack) {
        return VkExportMetalObjectCreateInfoEXT.calloc(stack).sType$Default()
                .exportObjectType(VK_EXPORT_METAL_OBJECT_TYPE_METAL_TEXTURE_BIT_EXT).address();
    }

    private static MemorySegment require(long ptr, String what) {
        if (ptr == 0) throw new IllegalStateException("Unavailable " + what);
        return MemorySegment.ofAddress(ptr);
    }

    private final class Structure implements RayStructures.Resource {
        private final MemorySegment ptr;

        Structure(MemorySegment ptr) { this.ptr = require(ptr.address(), "Metal acceleration structure"); }
        @Override public long handle() { return ptr.address(); }
        @Override public void release() {
            try {
                release.invokeExact(ptr);
            } catch (Throwable ex) {
                throw new IllegalStateException(ex);
            }
        }
    }

    @Override public RayStructures.Resource bottom(VkCommandBuffer cmd, float[] xyz) throws Throwable {
        try (var arena = Arena.ofConfined()) {
            return new Structure((MemorySegment) buildBottom.invokeExact(scene, arena.allocateFrom(JAVA_FLOAT, xyz), xyz.length / 9));
        }
    }

    @Override public RayStructures.Resource top(VkCommandBuffer cmd, List<Instance> parts,
                                                long[] handles) throws Throwable {
        try (var arena = Arena.ofConfined()) {
            int[] offsets = new int[3 * parts.size()];
            for (int i = 0; i < parts.size(); i++) {
                var part = parts.get(i);
                offsets[3*i] = part.x();
                offsets[3*i+1] = part.y();
                offsets[3*i+2] = part.z();
            }
            return new Structure((MemorySegment) buildTop.invokeExact(scene, arena.allocateFrom(JAVA_LONG, handles),
                    arena.allocateFrom(JAVA_INT, offsets), parts.size()));
        }
    }

    final class Link implements AutoCloseable {
        private MemorySegment input, output, event;
        private MemorySegment water = MemorySegment.NULL, reflections = MemorySegment.NULL;

        void connectWater(long positions, long distances) {
            try (var stack = MemoryStack.stackPush()) {
                var a = VkExportMetalTextureInfoEXT.calloc(stack).sType$Default().image(positions).plane(VK_IMAGE_ASPECT_PLANE_0_BIT);
                var b = VkExportMetalTextureInfoEXT.calloc(stack).sType$Default().image(distances).plane(VK_IMAGE_ASPECT_PLANE_0_BIT);
                vkExportMetalObjectsEXT(device, VkExportMetalObjectsInfoEXT.calloc(stack).sType$Default().pNext(a).pNext(b));
                water = require(a.mtlTexture(), "Metal water position texture");
                reflections = require(b.mtlTexture(), "Metal reflection distance texture");
            }
        }
        long semaphore;

        void connect(long src, long dst) {
            try (var stack = MemoryStack.stackPush()) {
                var type = VkSemaphoreTypeCreateInfo.calloc(stack).sType$Default().semaphoreType(VK_SEMAPHORE_TYPE_TIMELINE);
                var info = VkSemaphoreCreateInfo.calloc(stack).sType$Default().pNext(type)
                        .pNext(VkExportMetalObjectCreateInfoEXT.calloc(stack).sType$Default()
                                .exportObjectType(VK_EXPORT_METAL_OBJECT_TYPE_METAL_SHARED_EVENT_BIT_EXT));
                var out = stack.mallocLong(1);
                check(vkCreateSemaphore(device, info, null, out), "Create shared timeline");
                semaphore = out.get(0);
                var shared = VkExportMetalSharedEventInfoEXT.calloc(stack).sType$Default().semaphore(semaphore);
                var a = VkExportMetalTextureInfoEXT.calloc(stack).sType$Default().image(src).plane(VK_IMAGE_ASPECT_PLANE_0_BIT);
                var b = VkExportMetalTextureInfoEXT.calloc(stack).sType$Default().image(dst).plane(VK_IMAGE_ASPECT_PLANE_0_BIT);
                var exports = VkExportMetalObjectsInfoEXT.calloc(stack).sType$Default().pNext(shared).pNext(a).pNext(b);
                vkExportMetalObjectsEXT(device, exports);
                event = require(shared.mtlSharedEvent(), "MTLSharedEvent");
                input = require(a.mtlTexture(), "Metal origin texture");
                output = require(b.mtlTexture(), "Metal result texture");
            }
        }

        void dispatch(long ready, long top, int sequence, int solids, float x, float y, float z) throws Throwable {
            dispatch(ready, top, sequence, solids, x, y, z, 0, 0, 0);
        }

        void dispatch(long ready, long top, int sequence, int solids, float x, float y, float z,
                      float eyeX, float eyeY, float eyeZ) throws Throwable {
            if ((int) trace.invokeExact(scene, MemorySegment.ofAddress(top), input, output, event, ready,
                    sequence, solids, x, y, z, water, reflections, eyeX, eyeY, eyeZ) != 1)
                throw new IllegalStateException("Incompatible Metal device, texture or command encoder");
        }

        void verify(long expected) {
            try (var stack = MemoryStack.stackPush()) {
                var counter = stack.mallocLong(1);
                check(vkGetSemaphoreCounterValue(device, semaphore, counter), "Read shared timeline");
                if (counter.get(0) != expected)
                    throw new AssertionError("Shared timeline " + counter.get(0) + " expected " + expected);
            }
        }

        @Override public void close() {
            if (semaphore != 0) vkDestroySemaphore(device, semaphore, null);
        }
    }

    @Override public void close() {
        try {
            if ((int) destroy.invokeExact(scene) != 1) throw new IllegalStateException("Metal ray submission failed");
        } catch (RuntimeException | Error ex) {
            throw ex;
        } catch (Throwable ex) {
            throw new IllegalStateException(ex);
        }
    }
}
