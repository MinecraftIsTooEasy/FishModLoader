package org.lwjglx.vulkan;

import org.lwjgl.system.MemoryStack;
import org.lwjgl.util.vma.*;
import org.lwjgl.vulkan.*;
import org.lwjglx.graphics.FrameMetrics;

import java.nio.IntBuffer;
import java.util.HashMap;
import java.util.Map;

import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL12.GL_TEXTURE_MAX_LEVEL;
import static org.lwjgl.util.vma.Vma.*;
import static org.lwjgl.vulkan.VK14.*;
import static org.lwjglx.vulkan.VulkanContext.check;

/** Mipmapped BGRA images used by MITE's texture manager. Queue writes in draw order. */
final class LegacyTextures implements AutoCloseable {
    private final LegacyScene scene;
    private final VulkanContext vk;
    private final Map<Integer, Texture> textures = new HashMap<>();
    private final Map<Integer, Long> samplers = new HashMap<>();
    private final int[] bound = new int[2];
    final boolean[] enabled = new boolean[2];
    private long pool;
    long layout, stateLayout;
    private int next = 1;
    int proxyWidth;
    private final Texture white = new Texture();

    private final class Texture {
        int min = GL_NEAREST, mag = GL_NEAREST, wrapS = GL_REPEAT, wrapT = GL_REPEAT;
        int maxLevel = 1000;
        Image image;

        int samplerKey() {
            boolean mipmapped = min == GL_NEAREST_MIPMAP_NEAREST || min == GL_LINEAR_MIPMAP_NEAREST
                    || min == GL_NEAREST_MIPMAP_LINEAR || min == GL_LINEAR_MIPMAP_LINEAR;
            boolean linear = min == GL_LINEAR || min == GL_LINEAR_MIPMAP_NEAREST || min == GL_LINEAR_MIPMAP_LINEAR;
            int lod = mipmapped ? Math.min(maxLevel, image.mips.lastUploaded()) : 0;
            return (mag == GL_LINEAR ? 1 : 0) | (linear ? 2 : 0)
                    | (wrapS != GL_REPEAT ? 4 : 0) | (wrapT != GL_REPEAT ? 8 : 0)
                    | (min == GL_NEAREST_MIPMAP_LINEAR || min == GL_LINEAR_MIPMAP_LINEAR ? 16 : 0)
                    | (lod << 5);
        }
    }

    // GL defines levels individually. Vulkan needs the complete extent when the image is created.
    static final class MipChain {
        final int width, height, levels;
        private int defined = 1, uploaded;

        MipChain(int width, int height) {
            this.width = width;
            this.height = height;
            levels = Integer.SIZE - Integer.numberOfLeadingZeros(Math.max(width, height));
        }

        int width(int level) { return Math.max(1, width >> level); }
        int height(int level) { return Math.max(1, height >> level); }

        void define(int level, int w, int h) {
            if (level < 0 || level >= levels || w != width(level) || h != height(level))
                throw new IllegalArgumentException("Invalid mip level " + level + " dimensions " + w + "x" + h);
            defined |= 1 << level;
            uploaded &= ~(1 << level);
        }

        void checkRegion(int level, int x, int y, int w, int h) {
            if (level < 0 || level >= levels || (defined & (1 << level)) == 0 || x < 0 || y < 0 || w <= 0 || h <= 0
                    || x > width(level) - w || y > height(level) - h)
                throw new IllegalArgumentException("Invalid texture region " + x + "," + y + " " + w + "x" + h
                        + " at level " + level + " of " + width + "x" + height);
        }

        void markUploaded(int level) { uploaded |= 1 << level; }

        // Never sample across a gap in a partially uploaded mip chain.
        int lastUploaded() { return Integer.numberOfTrailingZeros(~uploaded) - 1; }
    }

    private final class Image implements AutoCloseable {
        final MipChain mips;
        long handle, allocation, view;
        boolean initialized;
        final Map<Integer, Long> sets = new HashMap<>();

        Image(int width, int height) {
            mips = new MipChain(width, height);
            try (var stack = MemoryStack.stackPush()) {
                var info = VkImageCreateInfo.calloc(stack).sType$Default().imageType(VK_IMAGE_TYPE_2D)
                        .format(VK_FORMAT_B8G8R8A8_UNORM).mipLevels(mips.levels).arrayLayers(1).samples(VK_SAMPLE_COUNT_1_BIT)
                        .usage(VK_IMAGE_USAGE_TRANSFER_DST_BIT | VK_IMAGE_USAGE_SAMPLED_BIT);
                info.extent().set(width, height, 1);
                var memory = VmaAllocationCreateInfo.calloc(stack).usage(VMA_MEMORY_USAGE_AUTO_PREFER_DEVICE);
                var out = stack.mallocLong(1);
                var pointer = stack.mallocPointer(1);
                check(vmaCreateImage(vk.allocator, info, memory, out, pointer, null), "Allocate texture");
                handle = out.get(0);
                allocation = pointer.get(0);
                var viewInfo = VkImageViewCreateInfo.calloc(stack).sType$Default().image(handle)
                        .viewType(VK_IMAGE_VIEW_TYPE_2D).format(info.format());
                viewInfo.subresourceRange().aspectMask(VK_IMAGE_ASPECT_COLOR_BIT).levelCount(mips.levels).layerCount(1);
                check(vkCreateImageView(vk.device, viewInfo, null, out), "Create texture view");
                view = out.get(0);
            } catch (Throwable failure) {
                close();
                throw failure;
            }
        }

        long descriptor(int flags) {
            return sets.computeIfAbsent(flags, key -> {
                try (var stack = MemoryStack.stackPush()) {
                    long sampler = samplers.computeIfAbsent(key, LegacyTextures.this::sampler);
                    var alloc = VkDescriptorSetAllocateInfo.calloc(stack).sType$Default()
                            .descriptorPool(pool).pSetLayouts(stack.longs(layout));
                    var out = stack.mallocLong(1);
                    check(vkAllocateDescriptorSets(vk.device, alloc, out), "Allocate texture descriptor");
                    var info = VkDescriptorImageInfo.calloc(1, stack);
                    info.get(0).sampler(sampler).imageView(view).imageLayout(VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL);
                    var write = VkWriteDescriptorSet.calloc(1, stack);
                    write.get(0).sType$Default().dstSet(out.get(0)).descriptorCount(1)
                            .descriptorType(VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER).pImageInfo(info);
                    vkUpdateDescriptorSets(vk.device, write, null);
                    return out.get(0);
                }
            });
        }

        void transfer(VkCommandBuffer cmd, Runnable copy) {
            long readers = VK_PIPELINE_STAGE_2_FRAGMENT_SHADER_BIT
                    | (vk.supportsCompute ? VK_PIPELINE_STAGE_2_COMPUTE_SHADER_BIT : 0);
            Frame.transition(cmd, handle, initialized ? VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL : VK_IMAGE_LAYOUT_UNDEFINED,
                    VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, readers,
                    VK_ACCESS_2_SHADER_SAMPLED_READ_BIT, VK_PIPELINE_STAGE_2_ALL_TRANSFER_BIT, VK_ACCESS_2_TRANSFER_WRITE_BIT);
            copy.run();
            Frame.transition(cmd, handle, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL,
                    VK_PIPELINE_STAGE_2_ALL_TRANSFER_BIT, VK_ACCESS_2_TRANSFER_WRITE_BIT,
                    readers, VK_ACCESS_2_SHADER_SAMPLED_READ_BIT);
            initialized = true;
        }

        @Override public void close() {
            for (long set : sets.values()) vkFreeDescriptorSets(vk.device, pool, set);
            if (view != 0) vkDestroyImageView(vk.device, view, null);
            if (handle != 0) vmaDestroyImage(vk.allocator, handle, allocation);
        }
    }

    LegacyTextures(LegacyScene scene) {
        this.scene = scene;
        this.vk = scene.vk;
        try (var stack = MemoryStack.stackPush()) {
            int compute = vk.supportsCompute ? VK_SHADER_STAGE_COMPUTE_BIT : 0;
            var binding = VkDescriptorSetLayoutBinding.calloc(1, stack);
            binding.get(0).descriptorCount(1).descriptorType(VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER)
                    .stageFlags(VK_SHADER_STAGE_FRAGMENT_BIT | compute);
            var info = VkDescriptorSetLayoutCreateInfo.calloc(stack).sType$Default().pBindings(binding);
            var out = stack.mallocLong(1);
            check(vkCreateDescriptorSetLayout(vk.device, info, null, out), "Create texture layout");
            layout = out.get(0);
            binding.get(0).descriptorType(VK_DESCRIPTOR_TYPE_STORAGE_BUFFER).stageFlags(GraphicsPipeline.STAGES | compute);
            check(vkCreateDescriptorSetLayout(vk.device, info, null, out), "Create draw state layout");
            stateLayout = out.get(0);
            var sizes = VkDescriptorPoolSize.calloc(2, stack);
            sizes.get(1).descriptorCount(4).type(VK_DESCRIPTOR_TYPE_STORAGE_BUFFER);
            sizes.get(0).descriptorCount(4096).type(VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER);
            var poolInfo = VkDescriptorPoolCreateInfo.calloc(stack).sType$Default().maxSets(4096)
                    .flags(VK_DESCRIPTOR_POOL_CREATE_FREE_DESCRIPTOR_SET_BIT).pPoolSizes(sizes);
            check(vkCreateDescriptorPool(vk.device, poolInfo, null, out), "Create texture pool");
            pool = out.get(0);
            white.image = new Image(1, 1);
            upload(white.image, 0, 0, 0, 1, 1, IntBuffer.wrap(new int[]{-1}));
        } catch (Throwable failure) {
            close();
            throw failure;
        }
    }

    private long sampler(int flags) {
        try (var stack = MemoryStack.stackPush()) {
            var info = VkSamplerCreateInfo.calloc(stack).sType$Default()
                    .magFilter((flags & 1) != 0 ? VK_FILTER_LINEAR : VK_FILTER_NEAREST)
                    .minFilter((flags & 2) != 0 ? VK_FILTER_LINEAR : VK_FILTER_NEAREST)
                    .mipmapMode((flags & 16) != 0 ? VK_SAMPLER_MIPMAP_MODE_LINEAR : VK_SAMPLER_MIPMAP_MODE_NEAREST)
                    .maxLod(flags >>> 5)
                    .addressModeU((flags & 4) != 0 ? VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE : VK_SAMPLER_ADDRESS_MODE_REPEAT)
                    .addressModeV((flags & 8) != 0 ? VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE : VK_SAMPLER_ADDRESS_MODE_REPEAT);
            var out = stack.mallocLong(1);
            check(vkCreateSampler(vk.device, info, null, out), "Create sampler");
            return out.get(0);
        }
    }

    int generate() { return next++; }
    int binding() { return bound[scene.unit]; }
    void bind(int id) { bound[scene.unit] = id; }
    private Texture active() { return textures.computeIfAbsent(bound[scene.unit], id -> new Texture()); }

    void delete(int id) {
        var old = textures.remove(id);
        if (old != null && old.image != null) scene.retired.add(old.image::close);
        for (int i = 0; i < bound.length; i++) if (bound[i] == id) bound[i] = 0;
    }

    long stateDescriptor(long existing, UploadBuffer buffer) {
        try (var stack = MemoryStack.stackPush()) {
            if (existing == 0) {
                var alloc = VkDescriptorSetAllocateInfo.calloc(stack).sType$Default()
                        .descriptorPool(pool).pSetLayouts(stack.longs(stateLayout));
                var out = stack.mallocLong(1);
                check(vkAllocateDescriptorSets(vk.device, alloc, out), "Allocate draw state descriptor");
                existing = out.get(0);
            }
            var info = VkDescriptorBufferInfo.calloc(1, stack);
            info.get(0).buffer(buffer.buffer).range(buffer.data.capacity());
            var write = VkWriteDescriptorSet.calloc(1, stack);
            write.get(0).sType$Default().dstSet(existing).descriptorCount(1)
                    .descriptorType(VK_DESCRIPTOR_TYPE_STORAGE_BUFFER).pBufferInfo(info);
            vkUpdateDescriptorSets(vk.device, write, null);
            return existing;
        }
    }

    void freeState(long set) { vkFreeDescriptorSets(vk.device, pool, set); }

    private Texture sampled(int unit) {
        Texture texture = enabled[unit] ? textures.get(bound[unit]) : null;
        return texture == null || texture.image == null || texture.image.mips.lastUploaded() < 0 ? white : texture;
    }

    boolean hasLightmap(boolean requireVanillaSize) {
        var map = sampled(1);
        return map != white && (!requireVanillaSize || map.image.mips.width == 16 && map.image.mips.height == 16);
    }

    long descriptor(int unit) {
        Texture texture = sampled(unit);
        return texture.image.descriptor(texture.samplerKey());
    }

    int parameter(int name) {
        var texture = active();
        return switch (name) {
            case GL_TEXTURE_MAG_FILTER -> texture.mag;
            case GL_TEXTURE_MIN_FILTER -> texture.min;
            case GL_TEXTURE_WRAP_S -> texture.wrapS;
            case GL_TEXTURE_WRAP_T -> texture.wrapT;
            case GL_TEXTURE_MAX_LEVEL -> texture.maxLevel;
            default -> throw new UnsupportedOperationException("Texture parameter " + name);
        };
    }

    void parameter(int name, int value) {
        var texture = active();
        switch (name) {
            case GL_TEXTURE_MAG_FILTER -> texture.mag = value;
            case GL_TEXTURE_MIN_FILTER -> texture.min = value;
            case GL_TEXTURE_WRAP_S -> texture.wrapS = value;
            case GL_TEXTURE_WRAP_T -> texture.wrapT = value;
            case GL_TEXTURE_MAX_LEVEL -> texture.maxLevel = Math.max(0, value);
        }
    }

    void allocate(int level, int width, int height) {
        if (width < 1 || height < 1 || width > vk.maxTextureSize || height > vk.maxTextureSize)
            throw new IllegalArgumentException("Invalid texture dimensions " + width + "x" + height);
        var texture = active();
        if (level != 0) {
            if (texture.image == null) throw new IllegalStateException("Missing base image for texture " + binding());
            texture.image.mips.define(level, width, height);
            return;
        }
        var replacement = new Image(width, height);
        if (texture.image != null) scene.retired.add(texture.image::close);
        texture.image = replacement;
    }

    void upload(int level, int x, int y, int w, int h, IntBuffer pixels) {
        upload(active().image, level, x, y, w, h, pixels);
    }

    private void upload(Image dst, int level, int x, int y, int w, int h, IntBuffer pixels) {
        if (dst == null) throw new IllegalStateException("Missing image for texture " + binding());
        dst.mips.checkRegion(level, x, y, w, h);
        int count = Math.multiplyExact(w, h);
        if (pixels.remaining() < count) throw new IllegalArgumentException("Insufficient texture data");
        var staging = new UploadBuffer(vk, Math.multiplyExact(count, 4), VK_BUFFER_USAGE_TRANSFER_SRC_BIT);
        scene.retired.add(staging::close);
        staging.data.asIntBuffer().put(pixels.slice(pixels.position(), count));
        staging.flush(count * 4);
        if (FrameMetrics.DETAIL) FrameMetrics.textureBytes += (long) count * 4;
        dst.mips.markUploaded(level);
        scene.transfer((cmd, image, width, height) -> dst.transfer(cmd, () -> {
            try (var stack = MemoryStack.stackPush()) {
                var region = VkBufferImageCopy.calloc(1, stack);
                region.get(0).imageSubresource().mipLevel(level).aspectMask(VK_IMAGE_ASPECT_COLOR_BIT).layerCount(1);
                region.get(0).imageOffset().set(x, y, 0);
                region.get(0).imageExtent().set(w, h, 1);
                vkCmdCopyBufferToImage(cmd, staging.buffer, dst.handle, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, region);
            }
        }));
    }

    void copy(int level, int dx, int dy, int x, int y, int w, int h) {
        Image dst = active().image;
        if (dst == null || x < 0 || y < 0) throw new IllegalArgumentException("Invalid texture copy");
        dst.mips.checkRegion(level, dx, dy, w, h);
        dst.mips.markUploaded(level);
        scene.transfer((LegacyScene.FrameCopy) (cmd, source, width, height) -> dst.transfer(cmd, () -> {
            // A small window may expose only part of the fixed 256x256 panorama viewport.
            int columns = Math.min(width - x, w), rows = Math.min(height - y, h);
            if (columns <= 0 || rows <= 0) return;
            try (var stack = MemoryStack.stackPush()) {
                Frame.transition(cmd, source, VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
                        VK_PIPELINE_STAGE_2_COLOR_ATTACHMENT_OUTPUT_BIT, VK_ACCESS_2_COLOR_ATTACHMENT_WRITE_BIT,
                        VK_PIPELINE_STAGE_2_BLIT_BIT, VK_ACCESS_2_TRANSFER_READ_BIT);
                var blit = VkImageBlit.calloc(1, stack);
                var region = blit.get(0);
                region.srcSubresource().aspectMask(VK_IMAGE_ASPECT_COLOR_BIT).layerCount(1);
                region.dstSubresource().mipLevel(level).aspectMask(VK_IMAGE_ASPECT_COLOR_BIT).layerCount(1);
                // GL copies from the lower left. Row zero of a sampled texture is its first row.
                region.srcOffsets(0).set(x, height - y, 0);
                region.srcOffsets(1).set(x + columns, height - y - rows, 1);
                region.dstOffsets(0).set(dx, dy, 0);
                region.dstOffsets(1).set(dx + columns, dy + rows, 1);
                vkCmdBlitImage(cmd, source, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
                        dst.handle, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, blit, VK_FILTER_NEAREST);
                Frame.transition(cmd, source, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL,
                        VK_PIPELINE_STAGE_2_BLIT_BIT, VK_ACCESS_2_TRANSFER_READ_BIT, VK_PIPELINE_STAGE_2_COLOR_ATTACHMENT_OUTPUT_BIT,
                        VK_ACCESS_2_COLOR_ATTACHMENT_READ_BIT | VK_ACCESS_2_COLOR_ATTACHMENT_WRITE_BIT);
            }
        }));
    }

    @Override public void close() {
        if (white.image != null) white.image.close();
        for (var texture : textures.values()) if (texture.image != null) texture.image.close();
        if (pool != 0) vkDestroyDescriptorPool(vk.device, pool, null);
        for (long sampler : samplers.values()) vkDestroySampler(vk.device, sampler, null);
        if (stateLayout != 0) vkDestroyDescriptorSetLayout(vk.device, stateLayout, null);
        if (layout != 0) vkDestroyDescriptorSetLayout(vk.device, layout, null);
    }
}
