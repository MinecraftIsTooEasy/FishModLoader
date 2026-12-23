package org.lwjglx.vulkan;

import org.lwjgl.system.MemoryStack;
import org.lwjgl.util.vma.VmaAllocationCreateInfo;
import org.lwjgl.vulkan.*;
import org.lwjglx.graphics.TerrainLightingScope.Instance;

import java.util.List;

import static org.lwjgl.util.vma.Vma.*;
import static org.lwjgl.vulkan.KHRAccelerationStructure.*;
import static org.lwjgl.vulkan.VK14.*;
import static org.lwjglx.vulkan.VulkanContext.check;

/** One BLAS per distinct local mesh, one translated instance per nonempty or unknown section. */
final class KhrRayScene implements RayStructures.Backend {
    private final VulkanContext vk;
    private static final int INPUT = VK_BUFFER_USAGE_ACCELERATION_STRUCTURE_BUILD_INPUT_READ_ONLY_BIT_KHR
            | VK_BUFFER_USAGE_SHADER_DEVICE_ADDRESS_BIT;
    private final int alignment;

    KhrRayScene(VulkanContext vk) {
        this.vk = vk;
        try (var stack = MemoryStack.stackPush()) {
            var props = VkPhysicalDeviceAccelerationStructurePropertiesKHR.calloc(stack).sType$Default();
            vkGetPhysicalDeviceProperties2(vk.physical, VkPhysicalDeviceProperties2.calloc(stack).sType$Default().pNext(props));
            alignment = props.minAccelerationStructureScratchOffsetAlignment();
        }
    }

    private long address(long buffer) {
        try (var stack = MemoryStack.stackPush()) {
            var info = VkBufferDeviceAddressInfo.calloc(stack).sType$Default().buffer(buffer);
            long value = vkGetBufferDeviceAddress(vk.device, info);
            if (value == 0) throw new IllegalStateException("Missing buffer device address");
            return value;
        }
    }

    private final class DeviceBuffer {
        long buffer, allocation;

        void create(long bytes, int usage) {
            try (var stack = MemoryStack.stackPush()) {
                var info = VkBufferCreateInfo.calloc(stack).sType$Default().size(bytes)
                        .usage(usage | VK_BUFFER_USAGE_SHADER_DEVICE_ADDRESS_BIT);
                var request = VmaAllocationCreateInfo.calloc(stack).usage(VMA_MEMORY_USAGE_AUTO_PREFER_DEVICE);
                var out = stack.mallocLong(1);
                var ptr = stack.mallocPointer(1);
                check(vmaCreateBuffer(vk.allocator, info, request, out, ptr, null), "Allocate AS buffer");
                buffer = out.get(0);
                allocation = ptr.get(0);
            }
        }

        void close() {
            if (buffer != 0) vmaDestroyBuffer(vk.allocator, buffer, allocation);
            buffer = 0;
        }
    }

    private final class Structure implements RayStructures.Resource {
        UploadBuffer input;
        final DeviceBuffer storage = new DeviceBuffer(), scratch = new DeviceBuffer();
        long handle;

        void build(VkCommandBuffer cmd, int type, VkAccelerationStructureGeometryKHR.Buffer geometry, int count, int nextStage) {
            try (var stack = MemoryStack.stackPush()) {
                var builds = VkAccelerationStructureBuildGeometryInfoKHR.calloc(1, stack);
                var build = builds.get(0).sType$Default().type(type).mode(VK_BUILD_ACCELERATION_STRUCTURE_MODE_BUILD_KHR)
                        .geometryCount(geometry.remaining()).pGeometries(geometry);
                var size = VkAccelerationStructureBuildSizesInfoKHR.calloc(stack).sType$Default();
                vkGetAccelerationStructureBuildSizesKHR(vk.device, VK_ACCELERATION_STRUCTURE_BUILD_TYPE_DEVICE_KHR,
                        build, stack.ints(count), size);
                storage.create(size.accelerationStructureSize(), VK_BUFFER_USAGE_ACCELERATION_STRUCTURE_STORAGE_BIT_KHR);
                var create = VkAccelerationStructureCreateInfoKHR.calloc(stack).sType$Default().buffer(storage.buffer)
                        .type(type).size(size.accelerationStructureSize());
                var out = stack.mallocLong(1);
                check(vkCreateAccelerationStructureKHR(vk.device, create, null, out), "Create AS");
                handle = out.get(0);
                scratch.create(Math.max(1L, size.buildScratchSize()) + alignment - 1, VK_BUFFER_USAGE_STORAGE_BUFFER_BIT);
                long aligned = (address(scratch.buffer) + alignment - 1) & -((long) alignment);
                build.dstAccelerationStructure(handle).scratchData().deviceAddress(aligned);
                var range = VkAccelerationStructureBuildRangeInfoKHR.calloc(stack).primitiveCount(count);
                vkCmdBuildAccelerationStructuresKHR(cmd, builds, stack.pointers(range.address()));
                var memory = VkMemoryBarrier2.calloc(1, stack);
                memory.get(0).sType$Default().srcStageMask(VK_PIPELINE_STAGE_ACCELERATION_STRUCTURE_BUILD_BIT_KHR)
                        .srcAccessMask(VK_ACCESS_ACCELERATION_STRUCTURE_WRITE_BIT_KHR).dstStageMask(nextStage | VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT)
                        .dstAccessMask(VK_ACCESS_ACCELERATION_STRUCTURE_READ_BIT_KHR);
                vkCmdPipelineBarrier2(cmd, VkDependencyInfo.calloc(stack).sType$Default().pMemoryBarriers(memory));
            }
        }

        @Override public long handle() { return handle; }

        @Override public void completed() {
            scratch.close();
            if (input != null) input.close();
            input = null;
        }

        @Override public void release() {
            completed();
            if (handle != 0) vkDestroyAccelerationStructureKHR(vk.device, handle, null);
            storage.close();
        }
    }

    @Override public RayStructures.Resource bottom(VkCommandBuffer cmd, float[] xyz) {
        var bottom = new Structure();
        try (var stack = MemoryStack.stackPush()) {
            int bytes = Math.multiplyExact(xyz.length, Float.BYTES);
            bottom.input = new UploadBuffer(vk, bytes, INPUT);
            bottom.input.data.asFloatBuffer().put(xyz);
            bottom.input.flush(bytes);
            var triangles = VkAccelerationStructureGeometryKHR.calloc(1, stack);
            var mesh = triangles.get(0).sType$Default().geometryType(VK_GEOMETRY_TYPE_TRIANGLES_KHR)
                    .flags(VK_GEOMETRY_OPAQUE_BIT_KHR).geometry().triangles();
            mesh.sType$Default().vertexFormat(VK_FORMAT_R32G32B32_SFLOAT).vertexStride(12).maxVertex(xyz.length / 3 - 1)
                    .indexType(VK_INDEX_TYPE_NONE_KHR).vertexData().deviceAddress(address(bottom.input.buffer));
            bottom.build(cmd, VK_ACCELERATION_STRUCTURE_TYPE_BOTTOM_LEVEL_KHR, triangles, xyz.length / 9,
                    VK_PIPELINE_STAGE_ACCELERATION_STRUCTURE_BUILD_BIT_KHR | VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT);
            return bottom;
        } catch (Throwable failure) {
            bottom.release();
            throw failure;
        }
    }

    @Override public RayStructures.Resource top(VkCommandBuffer cmd, List<Instance> parts, long[] handles) {
        var top = new Structure();
        try (var stack = MemoryStack.stackPush()) {
            int size = VkAccelerationStructureInstanceKHR.SIZEOF;
            int bytes = parts.size() * size;
            top.input = new UploadBuffer(vk, bytes + 15, INPUT);
            long base = address(top.input.buffer);
            int offset = (int)(-base & 15L);
            var instance = VkAccelerationStructureInstanceKHR.calloc(stack).mask(255);
            instance.transform().matrix(0, 1).matrix(5, 1).matrix(10, 1);
            var reference = VkAccelerationStructureDeviceAddressInfoKHR.calloc(stack).sType$Default();
            for (int i = 0; i < parts.size(); i++) {
                long blas = vkGetAccelerationStructureDeviceAddressKHR(vk.device, reference.accelerationStructure(handles[i]));
                if (blas == 0) throw new IllegalStateException("Missing BLAS address");
                var part = parts.get(i);
                instance.accelerationStructureReference(blas).transform()
                        .matrix(3, part.x()).matrix(7, part.y()).matrix(11, part.z());
                new VkAccelerationStructureInstanceKHR(top.input.data.position(offset + i * size)).set(instance);
            }
            top.input.flush(offset, bytes);
            var objects = VkAccelerationStructureGeometryKHR.calloc(1, stack);
            objects.get(0).sType$Default().geometryType(VK_GEOMETRY_TYPE_INSTANCES_KHR)
                    .geometry().instances().sType$Default().data().deviceAddress(base + offset);
            top.build(cmd, VK_ACCELERATION_STRUCTURE_TYPE_TOP_LEVEL_KHR, objects, parts.size(), VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT);
            return top;
        } catch (Throwable failure) {
            top.release();
            throw failure;
        }
    }
}
