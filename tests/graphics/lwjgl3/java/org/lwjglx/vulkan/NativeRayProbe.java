package org.lwjglx.vulkan;

import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.*;
import org.lwjglx.vulkan.RayTerrain.Mode;

import static org.lwjgl.util.vma.Vma.*;
import static org.lwjgl.vulkan.EXTMetalObjects.*;
import static org.lwjgl.vulkan.KHRAccelerationStructure.VK_DESCRIPTOR_TYPE_ACCELERATION_STRUCTURE_KHR;
import static org.lwjgl.vulkan.VK14.*;
import static org.lwjglx.vulkan.VulkanContext.check;

/** Batch all frames before reading any results. Run as a separate process with a timeout. */
public final class NativeRayProbe implements AutoCloseable {
    private static final int FRAMES = 16;
    private static final int GENERAL = VK_IMAGE_LAYOUT_GENERAL;
    private static final int COMPUTE = VK_PIPELINE_BIND_POINT_COMPUTE;
    // The first four bindings are common to both paths. KHR also needs the TLAS and a writable result image.
    private static final int[] BINDING = {0, 1, 2, 5, 3, 4};
    private static final int[] TYPES = {VK_DESCRIPTOR_TYPE_STORAGE_IMAGE, VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER,
            VK_DESCRIPTOR_TYPE_STORAGE_BUFFER, VK_DESCRIPTOR_TYPE_STORAGE_BUFFER,
            VK_DESCRIPTOR_TYPE_ACCELERATION_STRUCTURE_KHR, VK_DESCRIPTOR_TYPE_STORAGE_IMAGE};
    private final VulkanContext vk;
    private final int width, height, bindingCount;
    private final Slot[] slots = {new Slot(), new Slot()};
    private long descriptors, pool, layout, pipeline, sampler, commands;
    private UploadBuffer results;
    private long queryPipeline;
    private final KhrRayScene khr;
    private MetalRayScene metal;
    private RayStructures structures;

    public static void main(String[] args) throws Throwable {
        boolean metal = VulkanContext.MAC && !Boolean.getBoolean("fish.probe.khr");
        try (var device = new RayProbeDevice(metal)) {
            if (!device.open()) {
                System.out.println("SKIP " + (metal ? "Metal interop" : "KHR Ray Query") + " unavailable");
                return;
            }
            // Exercise cleanup after the producer submits, before the consumer gets a command.
            try (var partial = new NativeRayProbe(device, 37, 19)) {
                partial.prepare(args);
                partial.produce(0, RayTerrain.Scene.TRIANGLE);
            }
            System.out.println("Early teardown passed");
            for (int[] size : new int[][]{{64, 32}, {129, 67}, {64, 32}}) {
                try (var test = new NativeRayProbe(device, size[0], size[1])) {
                    test.run(args, Mode.TRIANGLE);
                }
            }
            try (var test = new NativeRayProbe(device, 32, 32)) {
                test.run(args, Mode.EDITS);
            }
            try (var test = new NativeRayProbe(device, 32, 32)) {
                test.run(args, Mode.SUN);
            }
            try (var test = new NativeRayProbe(device, 32, 32)) {
                test.run(args, Mode.DRAIN);
            }
        }
    }

    private NativeRayProbe(RayProbeDevice device, int width, int height) {
        vk = device.vk;
        khr = device.metal ? null : new KhrRayScene(vk);
        bindingCount = device.metal ? 4 : TYPES.length;
        this.width = width;
        this.height = height;
    }

    private final class Slot {
        final ColorTarget origins = new ColorTarget(), distances = new ColorTarget();
        MetalRayScene.Link link;
        UploadBuffer voxels;
        long set, fence, top;
        VkCommandBuffer producer, consumer;
        boolean pending;
        RayTerrain.Scene scene;

        void create() {
            try (var stack = MemoryStack.stackPush()) {
                int usage = VK_IMAGE_USAGE_STORAGE_BIT | VK_IMAGE_USAGE_SAMPLED_BIT;
                long next = khr != null ? 0 : RayProbeDevice.export(stack, VK_EXPORT_METAL_OBJECT_TYPE_METAL_TEXTURE_BIT_EXT);
                origins.create(vk, width, height, TerrainTargets.GEOMETRY, usage, next);
                distances.create(vk, width, height, VK_FORMAT_R32_SFLOAT, usage, next);
                voxels = new UploadBuffer(vk, RayTerrain.Scene.TRIANGLE.grid().bytes, VK_BUFFER_USAGE_STORAGE_BUFFER_BIT);
                var out = stack.mallocLong(1);
                check(vkCreateFence(vk.device, VkFenceCreateInfo.calloc(stack).sType$Default(), null, out), "Create slot fence");
                fence = out.get(0);
                if (metal != null) {
                    link = metal.new Link();
                    link.connect(origins.image, distances.image);
                }
            }
        }

        void await(int index) {
            if (!pending) return;
            check(vkWaitForFences(vk.device, fence, true, 10_000_000_000L), "Wait for ray slot");
            check(vkResetFences(vk.device, fence), "Reset ray slot");
            pending = false;
            check(vkResetCommandBuffer(producer, 0), "Reset producer");
            check(vkResetCommandBuffer(consumer, 0), "Reset consumer");
            structures.completed(index);
        }

        void close() {
            try {
                if (link != null) link.close();
            } finally {
                if (fence != 0) vkDestroyFence(vk.device, fence, null);
                if (voxels != null) voxels.close();
                distances.close(vk);
                origins.close(vk);
            }
        }
    }

    private void createPipeline() {
        try (var stack = MemoryStack.stackPush()) {
            var out = stack.mallocLong(1);
            var bindings = VkDescriptorSetLayoutBinding.calloc(bindingCount, stack);
            var sizes = VkDescriptorPoolSize.calloc(bindingCount, stack);
            for (int i = 0; i < bindingCount; i++) {
                bindings.get(i).binding(BINDING[i]).descriptorCount(1).descriptorType(TYPES[i]).stageFlags(VK_SHADER_STAGE_COMPUTE_BIT);
                sizes.get(i).type(TYPES[i]).descriptorCount(slots.length);
            }
            check(vkCreateDescriptorSetLayout(vk.device, VkDescriptorSetLayoutCreateInfo.calloc(stack).sType$Default()
                    .pBindings(bindings), null, out), "Create probe descriptor layout");
            descriptors = out.get(0);
            var poolInfo = VkDescriptorPoolCreateInfo.calloc(stack).sType$Default().maxSets(slots.length).pPoolSizes(sizes);
            check(vkCreateDescriptorPool(vk.device, poolInfo, null, out), "Create probe descriptor pool");
            pool = out.get(0);
            check(vkCreateSampler(vk.device, VkSamplerCreateInfo.calloc(stack).sType$Default(), null, out), "Create sampler");
            sampler = out.get(0);
            var allocate = VkDescriptorSetAllocateInfo.calloc(stack).sType$Default().descriptorPool(pool)
                    .pSetLayouts(stack.longs(descriptors));
            for (var slot : slots) {
                check(vkAllocateDescriptorSets(vk.device, allocate, out), "Allocate probe set");
                slot.set = out.get(0);
            }
            var constants = VkPushConstantRange.calloc(1, stack);
            constants.get(0).stageFlags(VK_SHADER_STAGE_COMPUTE_BIT).size(20);
            var create = VkPipelineLayoutCreateInfo.calloc(stack).sType$Default().pPushConstantRanges(constants)
                    .pSetLayouts(stack.longs(descriptors));
            check(vkCreatePipelineLayout(vk.device, create, null, out), "Create probe layout");
            layout = out.get(0);
            pipeline = compute(vk.device, layout, "rays.comp.spv");
        }
    }

    static long compute(VkDevice device, long layout, String shader) {
        long module = GraphicsPipeline.shader(device, shader);
        try (var stack = MemoryStack.stackPush()) {
            var info = VkComputePipelineCreateInfo.calloc(1, stack);
            info.get(0).sType$Default().layout(layout).stage().sType$Default()
                    .stage(VK_SHADER_STAGE_COMPUTE_BIT).module(module).pName(stack.UTF8("main"));
            var out = stack.mallocLong(1);
            check(vkCreateComputePipelines(device, 0, info, null, out), "Create " + shader);
            return out.get(0);
        } finally {
            vkDestroyShaderModule(device, module, null);
        }
    }

    private VkCommandBuffer allocate(MemoryStack stack) {
        var allocation = VkCommandBufferAllocateInfo.calloc(stack).sType$Default().commandPool(commands)
                .level(VK_COMMAND_BUFFER_LEVEL_PRIMARY).commandBufferCount(1);
        var ptr = stack.mallocPointer(1);
        check(vkAllocateCommandBuffers(vk.device, allocation, ptr), "Allocate command");
        return new VkCommandBuffer(ptr.get(0), vk.device);
    }

    private void bind(MemoryStack stack, Slot slot) {
        var writes = VkWriteDescriptorSet.calloc(bindingCount, stack);
        for (int i = 0; i < writes.capacity(); i++) writes.get(i).sType$Default().dstSet(slot.set).dstBinding(BINDING[i])
                .descriptorCount(1).descriptorType(TYPES[i]);
        var src = VkDescriptorImageInfo.calloc(1, stack);
        src.get(0).imageView(slot.origins.view).imageLayout(GENERAL);
        writes.get(0).pImageInfo(src);
        var dst = VkDescriptorImageInfo.calloc(1, stack);
        dst.get(0).sampler(sampler).imageView(slot.distances.view).imageLayout(GENERAL);
        writes.get(1).pImageInfo(dst);
        var buffer = VkDescriptorBufferInfo.calloc(1, stack);
        buffer.get(0).buffer(results.buffer).range(VK_WHOLE_SIZE);
        writes.get(2).pBufferInfo(buffer);
        var grid = VkDescriptorBufferInfo.calloc(1, stack);
        grid.get(0).buffer(slot.voxels.buffer).range(VK_WHOLE_SIZE);
        writes.get(3).pBufferInfo(grid);
        if (khr != null && slot.top != 0) bindKhr(stack, writes, slot.distances.view, slot.top);
        vkUpdateDescriptorSets(vk.device, writes, null);
    }

    private void produce(int frame, RayTerrain.Scene scene) throws Throwable {
        int index = frame % slots.length;
        var slot = slots[index];
        slot.await(index);
        slot.scene = scene;
        var grid = scene.grid();
        grid.header(slot.voxels.data);
        slot.voxels.data.asIntBuffer().put(grid.headerSize / 4, grid.pages);
        slot.voxels.flush(grid.bytes);
        submit(frame, false);
    }

    private void submit(int frame, boolean collect) throws Throwable {
        var slot = slots[frame % slots.length];
        long ready = 2L * (frame / slots.length) + 1;
        try (var stack = MemoryStack.stackPush()) {
            var cmd = collect ? slot.consumer : slot.producer;
            check(vkBeginCommandBuffer(cmd, VkCommandBufferBeginInfo.calloc(stack).sType$Default()
                    .flags(VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT)), "Begin probe");
            if (!collect) {
                var parts = slot.scene.mesh().instances().stream().map(part ->
                        new org.lwjglx.graphics.TerrainLightingScope.Instance(part.xyz(), part.x(), part.y(), part.z())).toList();
                slot.top = structures.update(frame % slots.length, cmd, parts);
                bind(stack, slot);
            }
            if (!collect && frame < slots.length) {
                for (var target : new ColorTarget[]{slot.origins, slot.distances})
                    Frame.transition(cmd, target.image, VK_IMAGE_LAYOUT_UNDEFINED, GENERAL,
                            VK_PIPELINE_STAGE_2_NONE, 0, VK_PIPELINE_STAGE_2_ALL_COMMANDS_BIT,
                            VK_ACCESS_2_MEMORY_WRITE_BIT | VK_ACCESS_2_MEMORY_READ_BIT);
            }
            vkCmdBindPipeline(cmd, COMPUTE, pipeline);
            vkCmdBindDescriptorSets(cmd, COMPUTE, layout, 0, stack.longs(slot.set), null);
            vkCmdPushConstants(cmd, layout, VK_SHADER_STAGE_COMPUTE_BIT, 0, stack.ints(frame, collect ? 1 : 0,
                    slot.scene.mode().ordinal(), slot.top == 0 ? -1 : slot.scene.mesh().solidInstances(), slot.scene.originX()));
            vkCmdDispatch(cmd, (width + 7) / 8, (height + 7) / 8, 1);
            if (!collect && khr != null && slot.top != 0)
                dispatchKhr(cmd, layout, slot.origins.image, slot.distances.image, width, height);
            if (collect) {
                var memory = VkMemoryBarrier2.calloc(1, stack);
                memory.get(0).sType$Default().srcStageMask(VK_PIPELINE_STAGE_2_COMPUTE_SHADER_BIT)
                        .srcAccessMask(VK_ACCESS_2_SHADER_WRITE_BIT).dstStageMask(VK_PIPELINE_STAGE_2_HOST_BIT)
                        .dstAccessMask(VK_ACCESS_2_HOST_READ_BIT);
                vkCmdPipelineBarrier2(cmd, VkDependencyInfo.calloc(stack).sType$Default().pMemoryBarriers(memory));
            }
            finish(cmd, slot, collect, ready);
            if (collect) slot.pending = true;
            else if (slot.link != null && slot.top != 0) slot.link.dispatch(ready, slot.top, slot.scene.mode().ordinal(), slot.scene.mesh().solidInstances(), 0, 0, 0);
        }
    }

    private void finish(VkCommandBuffer cmd, Slot slot, boolean collect, long ready) {
        try (var stack = MemoryStack.stackPush()) {
            check(vkEndCommandBuffer(cmd), "End probe");
            var command = VkCommandBufferSubmitInfo.calloc(1, stack);
            command.get(0).sType$Default().commandBuffer(cmd);
            var submit = VkSubmitInfo2.calloc(1, stack);
            var info = submit.get(0).sType$Default().pCommandBufferInfos(command);
            // Empty known scenes need no Metal pass. Vulkan advances the even timeline value itself.
            if (slot.link != null && (slot.top != 0 || collect)) {
                var signal = VkSemaphoreSubmitInfo.calloc(1, stack);
                signal.get(0).sType$Default().semaphore(slot.link.semaphore).value(collect ? ready + 1 : ready)
                        .stageMask(VK_PIPELINE_STAGE_2_ALL_COMMANDS_BIT);
                if (collect && slot.top != 0) info.pWaitSemaphoreInfos(signal);
                else info.pSignalSemaphoreInfos(signal);
            }
            check(vkQueueSubmit2(vk.graphics, submit, collect ? slot.fence : 0), "Submit ray probe");
        }
    }

    private void prepare(String[] args) throws Throwable {
        if (khr == null) metal = new MetalRayScene(vk.device, java.nio.file.Path.of(args[0]), java.nio.file.Files.readString(java.nio.file.Path.of(args[1])));
        structures = new RayStructures(metal != null ? metal : khr);
        for (var slot : slots) slot.create();
        results = new UploadBuffer(vk, width * height * FRAMES * 4 * 8, VK_BUFFER_USAGE_STORAGE_BUFFER_BIT);
        try (var stack = MemoryStack.stackPush()) {
            var out = stack.mallocLong(1);
            var commandPool = VkCommandPoolCreateInfo.calloc(stack).sType$Default().queueFamilyIndex(vk.graphicsFamily)
                    .flags(VK_COMMAND_POOL_CREATE_RESET_COMMAND_BUFFER_BIT);
            check(vkCreateCommandPool(vk.device, commandPool, null, out), "Create probe command pool");
            commands = out.get(0);
            for (var slot : slots) {
                slot.producer = allocate(stack);
                slot.consumer = allocate(stack);
            }
        }
        createPipeline();
    }

    private void run(String[] args, Mode mode) throws Throwable {
        prepare(args);
        boolean edits = mode == Mode.EDITS;
        var terrain = mode == Mode.TRIANGLE ? null : new RayTerrain();
        int frames = edits ? FRAMES * 4 : FRAMES;
        for (int base = 0; base < frames; base += slots.length) {
            // Change the scene before the previous frame has even submitted its Vulkan consumer.
            for (int i = 0; i < slots.length; i++)
                produce(base + i, terrain == null ? RayTerrain.Scene.TRIANGLE : terrain.next(mode));
            for (int i = 0; i < slots.length; i++) submit(base + i, true);
        }
        for (int i = 0; i < slots.length; i++) {
            slots[i].await(i);
            if (slots[i].link != null) slots[i].link.verify(2L * frames / slots.length);
        }
        verify(mode, frames);
        vmaInvalidateAllocation(vk.allocator, results.allocation, 0, VK_WHOLE_SIZE);
        int hits = 0, unknown = 0;
        for (int f = 0; f < frames; f++) for (int y = 0; y < height; y++) for (int x = 0; x < width; x++) {
            float expected = RayTerrain.Scene.expected(mode.stage(f), edits ? f / 4 : f, x, y);
            int offset = ((f * height + y) * width + x) * 8;
            float actual = results.data.getFloat(offset), dda = results.data.getFloat(offset + 4);
            if (!(Math.abs(actual - expected) < 1e-4f && Math.abs(dda - expected) < 1e-4f
                    && Math.abs(actual - dda) < 1e-4f))
                throw new AssertionError("frame %d pixel %d,%d expected %f native %f reference %f"
                        .formatted(f, x, y, expected, actual, dda));
            if (expected >= 0 && expected < 24) hits++;
            else if (edits && expected < 0) unknown++;
        }
        System.out.printf("%s %dx%d %d frames: %d hits, %d misses, %d unknown verified%n", mode, width, height, frames,
                hits, width * height * frames - hits - unknown, unknown);
    }

    private void bindKhr(MemoryStack stack, VkWriteDescriptorSet.Buffer writes, long distances, long top) {
        var scene = VkWriteDescriptorSetAccelerationStructureKHR.calloc(stack).sType$Default()
                .pAccelerationStructures(stack.longs(top));
        writes.get(4).pNext(scene);
        var image = VkDescriptorImageInfo.calloc(1, stack);
        image.get(0).imageView(distances).imageLayout(VK_IMAGE_LAYOUT_GENERAL);
        writes.get(5).pImageInfo(image);
    }

    private void dispatchKhr(VkCommandBuffer cmd, long layout, long src, long dst, int width, int height) {
        if (queryPipeline == 0) queryPipeline = NativeRayProbe.compute(vk.device, layout, "query.comp.spv");
        Frame.transition(cmd, src, VK_IMAGE_LAYOUT_GENERAL, VK_IMAGE_LAYOUT_GENERAL,
                VK_PIPELINE_STAGE_2_COMPUTE_SHADER_BIT, VK_ACCESS_2_SHADER_WRITE_BIT,
                VK_PIPELINE_STAGE_2_COMPUTE_SHADER_BIT, VK_ACCESS_2_SHADER_READ_BIT);
        vkCmdBindPipeline(cmd, VK_PIPELINE_BIND_POINT_COMPUTE, queryPipeline);
        vkCmdDispatch(cmd, (width + 7) / 8, (height + 7) / 8, 1);
        Frame.transition(cmd, dst, VK_IMAGE_LAYOUT_GENERAL, VK_IMAGE_LAYOUT_GENERAL,
                VK_PIPELINE_STAGE_2_COMPUTE_SHADER_BIT, VK_ACCESS_2_SHADER_WRITE_BIT,
                VK_PIPELINE_STAGE_2_COMPUTE_SHADER_BIT, VK_ACCESS_2_SHADER_READ_BIT);
    }

    private void verify(RayTerrain.Mode mode, int frames) {
        var stats = structures.stats();
        int created = stats.created(), reused = stats.reused(), retired = stats.retired(), peak = stats.peak();
        int topCreated = stats.topCreated(), topReused = stats.topReused(), empty = stats.empty();
        System.out.printf("BLAS built=%d reused=%d retired=%d peakRetained=%d TLAS built=%d reused=%d empty=%d%n",
                created, reused, retired, peak, topCreated, topReused, empty);
        if (created - retired != structures.live() || topCreated + topReused + empty != frames || topReused == 0 ||
                switch (mode) {
                    case TRIANGLE -> topCreated != 1 || created != 1 || retired != 0;
                    case EDITS -> reused == 0 || retired == 0 || topCreated < 4 || peak > 30;
                    case DRAIN -> empty != frames / 2 || retired != created || structures.live() != 0;
                    case SUN -> topCreated != frames / 2 || reused != created * (topCreated - 1) || retired != 0;
                })
            throw new AssertionError("Missing structure reuse or retirement");
    }

    @Override public void close() {
        if (commands != 0) {
            vkQueueWaitIdle(vk.graphics);
            vkDestroyCommandPool(vk.device, commands, null);
        }
        if (queryPipeline != 0) vkDestroyPipeline(vk.device, queryPipeline, null);
        if (pipeline != 0) vkDestroyPipeline(vk.device, pipeline, null);
        if (layout != 0) vkDestroyPipelineLayout(vk.device, layout, null);
        if (pool != 0) vkDestroyDescriptorPool(vk.device, pool, null);
        if (descriptors != 0) vkDestroyDescriptorSetLayout(vk.device, descriptors, null);
        if (sampler != 0) vkDestroySampler(vk.device, sampler, null);
        if (results != null) results.close();
        try {
            if (metal != null) metal.close();
        } finally {
            if (structures != null) structures.close();
            for (var slot : slots) slot.close();
        }
    }
}
