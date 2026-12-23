package org.lwjglx.vulkan;

import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.*;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;

import static org.lwjgl.vulkan.KHRAccelerationStructure.VK_DESCRIPTOR_TYPE_ACCELERATION_STRUCTURE_KHR;
import static org.lwjgl.vulkan.VK14.*;
import static org.lwjglx.vulkan.VulkanContext.check;

/** Shared scene for sunlight, reflections and indirect light. Vulkan owns accumulation and compositing. */
final class NativeSun implements AutoCloseable {
    private static final boolean MAC = VulkanContext.MAC;
    private static final boolean WATER = VulkanContext.NATIVE_WATER;
    private static final boolean GI = VulkanContext.GI;
    // Low byte is the frame sequence. The offline probe reserves values below 256.
    private static final int TERRAIN_PASS = 256, WATER_PASS = 512, BOUNCE_PASS = 1024;
    private static final int BINDINGS = MAC && WATER ? 3 : 1;
    private static final int TYPE = MAC ? VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER : VK_DESCRIPTOR_TYPE_ACCELERATION_STRUCTURE_KHR;
    private final VulkanContext vk;
    private final Slot[] slots = {new Slot(), new Slot()};
    private MetalRayScene metal;
    private RayStructures structures;
    private long descriptors, pool, sampler;
    private NativeWater water;
    long layout, pipeline;
    private int dispatches;

    NativeSun(VulkanContext vk) { this.vk = vk; }

    private final class Slot {
        final ColorTarget distances = new ColorTarget();
        MetalRayScene.Link link;
        long set, sequence;

        void bind(long top) {
            try (var stack = MemoryStack.stackPush()) {
                var writes = VkWriteDescriptorSet.calloc(BINDINGS, stack);
                var write = writes.get(0).sType$Default().dstSet(set).descriptorCount(1).descriptorType(TYPE);
                if (MAC) {
                    for (int i = 0; i < BINDINGS; i++) {
                        var info = VkDescriptorImageInfo.calloc(1, stack);
                        long view = i == 0 ? distances.view : i == 1 ? water.positions.view : water.distances.view;
                        info.get(0).sampler(sampler).imageView(view).imageLayout(VK_IMAGE_LAYOUT_GENERAL);
                        writes.get(i).sType$Default().dstSet(set).dstBinding(i).descriptorCount(1).descriptorType(TYPE).pImageInfo(info);
                    }
                } else {
                    write.pNext(VkWriteDescriptorSetAccelerationStructureKHR.calloc(stack).sType$Default()
                            .pAccelerationStructures(stack.longs(top)));
                }
                vkUpdateDescriptorSets(vk.device, writes, null);
            }
        }

        void close() {
            if (link != null) link.close();
            distances.close(vk);
        }
    }

    void create(LegacyTextures textures, TerrainTargets targets, int width, int height) throws Throwable {
        if (MAC) {
            try (var input = NativeSun.class.getResourceAsStream("shadow.metal")) {
                if (input == null) throw new IllegalStateException("Missing shadow.metal");
                metal = new MetalRayScene(vk.device, Path.of(System.getProperty("fish.rt.metalLibrary")),
                        (WATER ? "#define WATER\n" : "") + (GI ? "#define GI\n" : "")
                                + new String(input.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
        structures = new RayStructures(MAC ? metal : new KhrRayScene(vk));
        try (var stack = MemoryStack.stackPush()) {
            var out = stack.mallocLong(1);
            var bindings = VkDescriptorSetLayoutBinding.calloc(BINDINGS, stack);
            for (int i = 0; i < BINDINGS; i++) {
                int stages = i == 0 ? VK_SHADER_STAGE_COMPUTE_BIT : VK_SHADER_STAGE_FRAGMENT_BIT;
                if (WATER && !MAC) stages |= VK_SHADER_STAGE_FRAGMENT_BIT;
                bindings.get(i).binding(i).descriptorType(TYPE).descriptorCount(1).stageFlags(stages);
            }
            check(vkCreateDescriptorSetLayout(vk.device, VkDescriptorSetLayoutCreateInfo.calloc(stack).sType$Default()
                    .pBindings(bindings), null, out), "Create sun descriptor layout");
            descriptors = out.get(0);
            var sizes = VkDescriptorPoolSize.calloc(1, stack);
            sizes.get(0).type(TYPE).descriptorCount(slots.length * BINDINGS);
            if (WATER) {
                water = new NativeWater(vk, width, height, descriptors);
                if (MAC) water.create(stack);
            }
            check(vkCreateDescriptorPool(vk.device, VkDescriptorPoolCreateInfo.calloc(stack).sType$Default()
                    .maxSets(slots.length).pPoolSizes(sizes), null, out), "Create sun pool");
            pool = out.get(0);
            if (MAC) {
                check(vkCreateSampler(vk.device, VkSamplerCreateInfo.calloc(stack).sType$Default(), null, out), "Create sun sampler");
                sampler = out.get(0);
            }
            var allocate = VkDescriptorSetAllocateInfo.calloc(stack).sType$Default().descriptorPool(pool)
                    .pSetLayouts(stack.longs(descriptors));
            for (var slot : slots) {
                check(vkAllocateDescriptorSets(vk.device, allocate, out), "Allocate sun descriptor");
                slot.set = out.get(0);
                if (!MAC) continue;
                slot.distances.create(vk, (width + 1) / 2, (height + 1) / 2, GI ? TerrainTargets.GEOMETRY : VK_FORMAT_R32_SFLOAT,
                        VK_IMAGE_USAGE_STORAGE_BIT | VK_IMAGE_USAGE_SAMPLED_BIT, MetalRayScene.exportTexture(stack));
                slot.bind(0);
                slot.link = metal.new Link();
                slot.link.connect(targets.geometry(), slot.distances.image);
                if (WATER) slot.link.connectWater(water.positions.image, water.distances.image);
            }
            var constants = VkPushConstantRange.calloc(1, stack);
            constants.get(0).stageFlags(VK_SHADER_STAGE_COMPUTE_BIT).size(96);
            var create = VkPipelineLayoutCreateInfo.calloc(stack).sType$Default().pPushConstantRanges(constants)
                    .pSetLayouts(stack.longs(textures.layout, textures.stateLayout, targets.layout, descriptors));
            check(vkCreatePipelineLayout(vk.device, create, null, out), "Create native sun layout");
            layout = out.get(0);
            pipeline = ComputePipeline.compile(vk, layout, (GI ? "shadow-gi" : "shadow")
                    + (MAC ? "-metal.comp.spv" : "-khr.comp.spv"));
        }
    }

    NativeWater water() { return water; }

    long trace(Frame frame, int index, boolean acquired, TerrainLightingData data, int sequence, boolean reflect) {
        if (!vk.nativeRays) return 0;
        var slot = slots[index];
        long top;
        try {
            structures.completed(index);
            boolean active = data.instances != null && data.solidInstances > 0 && (data.sun.w > 0 || data.indirect() || reflect);
            top = structures.update(index, frame.cmd, active ? data.instances : List.of());
            if (top == 0) return 0;
            if (!MAC) slot.bind(top);
        } catch (Throwable failure) {
            disable(vk, failure);
            return 0;
        }
        if (MAC) {
            if (slot.sequence == 0)
                Frame.transition(frame.cmd, slot.distances.image, VK_IMAGE_LAYOUT_UNDEFINED, VK_IMAGE_LAYOUT_GENERAL,
                        VK_PIPELINE_STAGE_2_NONE, 0, VK_PIPELINE_STAGE_2_ALL_COMMANDS_BIT, VK_ACCESS_2_MEMORY_WRITE_BIT);
            long ready = ++slot.sequence;
            frame.split(vk, acquired, slot.link.semaphore, ready);
            try {
                int flags = TERRAIN_PASS | (reflect ? WATER_PASS : 0) | (GI ? BOUNCE_PASS : 0);
                slot.link.dispatch(ready, top, flags | (sequence & 255), data.solidInstances, data.sun.x, data.sun.y, data.sun.z,
                        eye(data.x, data.inverse.m30()), eye(data.y, data.inverse.m31()), eye(data.z, data.inverse.m32()));
            } catch (Throwable failure) {
                disable(vk, failure);
                return 0;
            }
            frame.metalSubmitted();
            slot.sequence++;
        }
        if (dispatches++ == 0) System.out.println("FishLoader native " + (WATER ? "terrain" : "sun") + " active via " + (MAC ? "Metal" : "KHR Ray Query")
                + ", solid instances " + data.solidInstances);
        return slot.set;
    }

    private static float eye(double coordinate, float translation) {
        return (float) (coordinate - Math.floor(coordinate / 16) * 16) + translation;
    }

    static void disable(VulkanContext vk, Throwable failure) {
        if (failure instanceof VulkanContext.DeviceLost lost) throw lost;
        if (failure instanceof VirtualMachineError error) throw error;
        vk.nativeRays = false;
        System.err.println("FishLoader native tracing disabled, using voxels: " + failure);
    }

    @Override public void close() {
        if (pipeline != 0) vkDestroyPipeline(vk.device, pipeline, null);
        if (layout != 0) vkDestroyPipelineLayout(vk.device, layout, null);
        if (pool != 0) vkDestroyDescriptorPool(vk.device, pool, null);
        if (descriptors != 0) vkDestroyDescriptorSetLayout(vk.device, descriptors, null);
        if (sampler != 0) vkDestroySampler(vk.device, sampler, null);
        try {
            if (metal != null) metal.close();
        } catch (IllegalStateException failure) {
            disable(vk, failure);
        } finally {
            if (structures != null) {
                System.out.println("FishLoader native " + (WATER ? "terrain" : "sun") + " dispatches " + dispatches + " " + structures.stats());
                structures.close();
            }
            for (var slot : slots) slot.close();
            if (water != null) water.close();
        }
    }
}
