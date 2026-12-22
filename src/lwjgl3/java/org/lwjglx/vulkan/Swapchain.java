package org.lwjglx.vulkan;

import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.*;
import org.lwjglx.graphics.FrameMetrics;

import static org.lwjgl.vulkan.KHRSurface.*;
import static org.lwjgl.vulkan.KHRSwapchain.*;
import static org.lwjgl.vulkan.VK14.*;
import static org.lwjglx.vulkan.VulkanContext.check;

/** All resources bound to a particular surface extent. Rebuilt only at a frame boundary. */
final class Swapchain implements AutoCloseable {
    private final VulkanContext vk;
    private final GraphicsPipeline pipeline;
    private final java.util.Map<LegacyScene.Style, GraphicsPipeline> pipelines = new java.util.HashMap<>();
    private long handle;
    private long[] images, views, ready;
    private int width, height, format;
    private boolean canRead, canBlit;
    private final Frame[] frames = { new Frame(), new Frame() };
    private int current;
    private LayerPresenter layer;
    private boolean offscreen;

    Swapchain(VulkanContext vk) {
        this.vk = vk;
        this.pipeline = new GraphicsPipeline(vk);
    }

    boolean create(long window, int pixelWidth, int pixelHeight, boolean vsync) {
        try (var stack = MemoryStack.stackPush()) {
            var caps = VkSurfaceCapabilitiesKHR.malloc(stack);
            check(vkGetPhysicalDeviceSurfaceCapabilitiesKHR(vk.physical, vk.surface, caps), "Get surface capabilities");
            width = caps.currentExtent().width();
            height = caps.currentExtent().height();
            if (width == -1) {
                width = Math.clamp(pixelWidth, caps.minImageExtent().width(), caps.maxImageExtent().width());
                height = Math.clamp(pixelHeight, caps.minImageExtent().height(), caps.maxImageExtent().height());
            }
            if (width == 0 || height == 0) return false;
            int count = caps.minImageCount() + 1;
            if (caps.maxImageCount() > 0) count = Math.min(count, caps.maxImageCount());
            format = chooseFormat(stack);
            int presentMode = choosePresentMode(stack, vsync);
            if (FrameMetrics.ENABLED) FrameMetrics.presentMode = presentMode;
            int usage = VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT;
            if ((caps.supportedUsageFlags() & usage) == 0) throw new IllegalStateException("No color attachment support");
            canRead = (caps.supportedUsageFlags() & VK_IMAGE_USAGE_TRANSFER_SRC_BIT) != 0;
            if (canRead) usage |= VK_IMAGE_USAGE_TRANSFER_SRC_BIT;
            boolean copy = !vsync && VulkanContext.COPY && (caps.supportedUsageFlags() & VK_IMAGE_USAGE_TRANSFER_DST_BIT) != 0;
            if (copy) usage |= VK_IMAGE_USAGE_TRANSFER_DST_BIT;
            var features = VkFormatProperties.malloc(stack);
            vkGetPhysicalDeviceFormatProperties(vk.physical, format, features);
            canBlit = (features.optimalTilingFeatures() & VK_FORMAT_FEATURE_BLIT_SRC_BIT) != 0;
            vkGetPhysicalDeviceFormatProperties(vk.physical, VK_FORMAT_B8G8R8A8_UNORM, features);
            canBlit &= (features.optimalTilingFeatures() & VK_FORMAT_FEATURE_BLIT_DST_BIT) != 0;
            var info = VkSwapchainCreateInfoKHR.calloc(stack).sType$Default().surface(vk.surface)
                    .minImageCount(count).imageFormat(format).imageColorSpace(VK_COLOR_SPACE_SRGB_NONLINEAR_KHR)
                    .imageArrayLayers(1).imageUsage(usage).preTransform(caps.currentTransform())
                    .compositeAlpha(Integer.lowestOneBit(caps.supportedCompositeAlpha()))
                    .presentMode(presentMode).clipped(true);
            info.imageExtent().set(width, height);
            if (vk.graphicsFamily != vk.presentFamily)
                info.imageSharingMode(VK_SHARING_MODE_CONCURRENT).pQueueFamilyIndices(stack.ints(vk.graphicsFamily, vk.presentFamily));
            var out = stack.mallocLong(1);
            check(vkCreateSwapchainKHR(vk.device, info, null, out), "Create swapchain");
            handle = out.get(0);
            var n = stack.mallocInt(1);
            check(vkGetSwapchainImagesKHR(vk.device, handle, n, null), "Count swapchain images");
            var handles = stack.mallocLong(n.get(0));
            check(vkGetSwapchainImagesKHR(vk.device, handle, n, handles), "Get swapchain images");
            images = new long[n.get(0)];
            views = new long[images.length];
            ready = new long[images.length];
            var view = VkImageViewCreateInfo.calloc(stack).sType$Default().viewType(VK_IMAGE_VIEW_TYPE_2D).format(format);
            view.subresourceRange().aspectMask(VK_IMAGE_ASPECT_COLOR_BIT).levelCount(1).layerCount(1);
            var semaphore = VkSemaphoreCreateInfo.calloc(stack).sType$Default();
            for (int i = 0; i < images.length; i++) {
                images[i] = handles.get(i);
                check(vkCreateImageView(vk.device, view.image(images[i]), null, out), "Create image view");
                views[i] = out.get(0);
                // Presentation may outlive the submission fence. Reuse only after reacquiring this image.
                check(vkCreateSemaphore(vk.device, semaphore, null, out), "Create presentation semaphore");
                ready[i] = out.get(0);
            }
            pipeline.create(format, null, null);
            for (var frame : frames) frame.create(vk);
            if (!vsync && (VulkanContext.LAYER || copy)) {
                try {
                    if (VulkanContext.LAYER && (!vk.metalObjects || format != VK_FORMAT_B8G8R8A8_UNORM))
                        throw new IllegalStateException("Missing VK_EXT_metal_objects or BGRA8");
                    if (VulkanContext.LAYER) LayerPresenter.checkExtent(width, height);
                    for (var frame : frames) frame.color.create(vk, width, height, format);
                    if (VulkanContext.LAYER) layer = LayerPresenter.create(vk.device, window, width, height);
                    offscreen = true;
                } catch (RuntimeException | LinkageError failure) {
                    for (var frame : frames) frame.color.close(vk);
                    System.err.println("Using direct swapchain: " + failure);
                }
            }
            FrameMetrics.presenter = layer != null ? "IOSurface" : offscreen ? "copy" : "direct";
            System.out.println("FishLoader Vulkan presenter " + FrameMetrics.presenter);
            System.out.println("FishLoader Vulkan swapchain " + width + "x" + height + ", images=" + images.length
                    + ", presentMode=" + presentMode + ", format=" + format);
            return true;
        }
    }

    private int chooseFormat(MemoryStack stack) {
        var n = stack.mallocInt(1);
        check(vkGetPhysicalDeviceSurfaceFormatsKHR(vk.physical, vk.surface, n, null), "Count surface formats");
        if (n.get(0) == 0) throw new IllegalStateException("No surface formats");
        var formats = VkSurfaceFormatKHR.malloc(n.get(0), stack);
        check(vkGetPhysicalDeviceSurfaceFormatsKHR(vk.physical, vk.surface, n, formats), "Get surface formats");
        for (int preferred : new int[]{VK_FORMAT_B8G8R8A8_UNORM, VK_FORMAT_R8G8B8A8_UNORM,
                VK_FORMAT_B8G8R8A8_SRGB, VK_FORMAT_R8G8B8A8_SRGB}) {
            for (var candidate : formats) {
                if (candidate.colorSpace() == VK_COLOR_SPACE_SRGB_NONLINEAR_KHR
                        && (candidate.format() == preferred || candidate.format() == VK_FORMAT_UNDEFINED)) return preferred;
            }
        }
        throw new IllegalStateException("No 8-bit RGBA/BGRA surface format");
    }

    private int choosePresentMode(MemoryStack stack, boolean vsync) {
        if (vsync) return VK_PRESENT_MODE_FIFO_KHR;
        var n = stack.mallocInt(1);
        check(vkGetPhysicalDeviceSurfacePresentModesKHR(vk.physical, vk.surface, n, null), "Count presentation modes");
        var modes = stack.mallocInt(n.get(0));
        check(vkGetPhysicalDeviceSurfacePresentModesKHR(vk.physical, vk.surface, n, modes), "Get presentation modes");
        int mode = VK_PRESENT_MODE_FIFO_KHR;
        for (int i = 0; i < n.get(0); i++) {
            if (modes.get(i) == VK_PRESENT_MODE_MAILBOX_KHR) return VK_PRESENT_MODE_MAILBOX_KHR;
            if (modes.get(i) == VK_PRESENT_MODE_IMMEDIATE_KHR) mode = VK_PRESENT_MODE_IMMEDIATE_KHR;
        }
        return mode;
    }

    void requireLegacySupport() {
        if (!canRead || !canBlit) throw new IllegalStateException("Surface lacks readback or panorama blits");
        try (var stack = MemoryStack.stackPush()) {
            var properties = VkFormatProperties.malloc(stack);
            vkGetPhysicalDeviceFormatProperties(vk.physical, DepthTarget.FORMAT, properties);
            if ((properties.optimalTilingFeatures() & VK_FORMAT_FEATURE_DEPTH_STENCIL_ATTACHMENT_BIT) == 0)
                throw new IllegalStateException("Missing D32 depth attachment support");
        }
    }

    void publishCompleted() {
        if (layer != null) layer.publishCompleted();
    }

    /** False requests recreation on the next non-minimized frame. */
    boolean draw(Readback capture, LegacyScene scene) {
        if (scene != null && !canBlit) throw new IllegalStateException("Surface does not support panorama blits");
        if ((capture != null || scene != null) && !canRead) throw new IllegalStateException("Surface does not support image readback");
        try (var stack = MemoryStack.stackPush()) {
            Frame frame = frames[current];
            long start = FrameMetrics.DETAIL ? System.nanoTime() : 0;
            frame.waitForCompletion(vk);
            if (FrameMetrics.DETAIL) FrameMetrics.fence += System.nanoTime() - start;
            var index = stack.mallocInt(1);
            if (FrameMetrics.DETAIL) start = System.nanoTime();
            int acquired = VK_SUCCESS;
            if (layer == null) acquired = vkAcquireNextImageKHR(vk.device, handle, -1L, frame.acquired, 0, index);
            else index.put(0, layer.acquire()); // drain completed fences before resetting this slot

            if (FrameMetrics.DETAIL) FrameMetrics.acquire += System.nanoTime() - start;
            if (acquired == VK_ERROR_OUT_OF_DATE_KHR) return false;
            if (acquired != VK_SUBOPTIMAL_KHR) check(acquired, "Acquire image");
            int i = index.get(0);
            if (FrameMetrics.DETAIL) start = System.nanoTime();
            long image = offscreen ? frame.color.image : images[i];
            long view = offscreen ? frame.color.view : views[i];
            frame.begin(vk, image);
            if (scene == null) {
                GraphicsPipeline.begin(frame.cmd, view, width, height, new org.joml.Vector4f(.01f,.02f,.04f,1), false, 0);
                pipeline.draw(frame.cmd, width, height, null, 0, 0, 0, 0, 0, 1);
            } else {
                long before = FrameMetrics.DETAIL ? System.nanoTime() : 0;
                frame.geometry.prepare(scene);
                if (FrameMetrics.DETAIL) {
                    FrameMetrics.geometry += System.nanoTime() - before;
                    FrameMetrics.draws += scene.draws.size();
                }
                int offset = 0;
                for (int d = 0; d <= scene.draws.size(); d++) {
                    var transfers = scene.transfers.get(d);
                    if (transfers != null) {
                        if (d != 0) {
                            vkCmdEndRendering(frame.cmd);
                            Frame.transition(frame.cmd, image, VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL,
                                    VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL, VK_PIPELINE_STAGE_2_COLOR_ATTACHMENT_OUTPUT_BIT,
                                    VK_ACCESS_2_COLOR_ATTACHMENT_WRITE_BIT, VK_PIPELINE_STAGE_2_COLOR_ATTACHMENT_OUTPUT_BIT,
                                    VK_ACCESS_2_COLOR_ATTACHMENT_READ_BIT | VK_ACCESS_2_COLOR_ATTACHMENT_WRITE_BIT);
                        }
                        for (var transfer : transfers) transfer.record(frame.cmd, image, width, height);
                    }
                    if (d == 0 || transfers != null) {
                        frame.depth.begin(vk, frame.cmd, width, height, d != 0);
                        GraphicsPipeline.begin(frame.cmd, view, width, height, scene.clear, d != 0, frame.depth.view);
                    }
                    if (d != 0 && scene.depthClears.get(d)) GraphicsPipeline.clearDepth(frame.cmd, width, height);
                    if (d == scene.draws.size()) break;
                    var draw = scene.draws.get(d);
                    var selected = pipelines.computeIfAbsent(draw.style(), style -> {
                        var created = new GraphicsPipeline(vk);
                        try { created.create(format, style, scene.textures); }
                        catch (Throwable failure) { created.close(); throw failure; }
                        return created;
                    });
                    var mesh = draw.mesh();
                    boolean dynamic = mesh.dynamic != null;
                    int count = scene.pages == null ? 1 : frame.geometry.group(d);
                    selected.draw(frame.cmd, width, height, draw, dynamic ? frame.geometry.dynamic() : mesh.fixed.buffer,
                            dynamic ? offset : count > 1 ? 0 : mesh.offset, frame.geometry.indices(), frame.geometry.stateSet,
                            count > 1 ? frame.geometry.commands() : 0, count);
                    d += count - 1;
                    if (dynamic) offset += mesh.dynamic.length;
                }
            }
            vkCmdEndRendering(frame.cmd);
            if (capture != null) capture.record(vk, frame.cmd, image, width, height, format);
            long destination = layer == null ? images[i] : i < 0 ? 0 : layer.images[i];
            if (offscreen && destination != 0) frame.color.copy(frame.cmd, destination, width, height, capture != null);
            if (FrameMetrics.DETAIL) FrameMetrics.record += System.nanoTime() - start;
            frame.submit(vk, destination, layer == null ? ready[i] : 0, capture != null, offscreen);
            if (scene != null) scene.transfers.clear();
            current = (current + 1) % frames.length;
            if (layer != null) {
                if (i >= 0) layer.submitted(i, frame.fence);
                else FrameMetrics.dropped++;
                if (capture != null) {
                    frame.waitForCompletion(vk);
                    capture.copy();
                }
                layer.publishCompleted();
                return true;
            }
            var info = VkPresentInfoKHR.calloc(stack).sType$Default().pWaitSemaphores(stack.longs(ready[i]))
                    .swapchainCount(1).pSwapchains(stack.longs(handle)).pImageIndices(index);
            if (FrameMetrics.DETAIL) start = System.nanoTime();
            int result = vkQueuePresentKHR(vk.presentation, info);
            if (FrameMetrics.ENABLED && (result == VK_SUCCESS || result == VK_SUBOPTIMAL_KHR)) FrameMetrics.published(FrameMetrics.sceneStart, FrameMetrics.submission);
            if (FrameMetrics.DETAIL) FrameMetrics.present += System.nanoTime() - start;
            if (capture != null) {
                frame.waitForCompletion(vk);
                capture.copy();
            }
            if (result == VK_ERROR_OUT_OF_DATE_KHR || result == VK_SUBOPTIMAL_KHR) return false;
            check(result, "Present image");
            return acquired == VK_SUCCESS;
        }
    }

    @Override public void close() {
        // Only teardown/recreation waits for both the graphics and present queues.
        if (handle != 0) vkDeviceWaitIdle(vk.device);
        if (layer != null) {
            layer.publishCompleted();
            layer.destroy();
        }
        for (var frame : frames) frame.destroy(vk);
        pipelines.values().forEach(GraphicsPipeline::close);
        pipeline.close();
        if (ready != null) for (long semaphore : ready) if (semaphore != 0) vkDestroySemaphore(vk.device, semaphore, null);
        if (views != null) for (long view : views) if (view != 0) vkDestroyImageView(vk.device, view, null);
        if (handle != 0) vkDestroySwapchainKHR(vk.device, handle, null);
    }
}
