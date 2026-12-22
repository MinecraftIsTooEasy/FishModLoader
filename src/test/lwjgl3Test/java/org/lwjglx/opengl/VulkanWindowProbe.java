package org.lwjglx.opengl;

import org.lwjglx.graphics.FrameMetrics;
import org.lwjglx.graphics.RendererMode;
import org.lwjglx.vulkan.VulkanRenderer;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;

/** Standalone SDL window. No game classes, GL context or legacy rendering calls. */
public final class VulkanWindowProbe {
    public static void main(String[] args) throws Exception {
        boolean preview = args.length != 0 && args[0].equals("preview");
        Display.setDisplayMode(new DisplayMode(640, 400));
        Display.setTitle("FishLoader · Vulkan 1.4");
        Display.setResizable(true);
        try {
            var renderer = Display.create(new PixelFormat(), RendererMode.requested());
            if (!(renderer instanceof VulkanRenderer vk) || !Display.isCurrent()) throw new AssertionError("Vulkan required");
            Display.setTitle("FishLoader · Vulkan " + Display.getVersion() + " · " + Display.getAdapter());
            if (preview) {
                while (!Display.isCloseRequested()) {
                    Display.update();
                    Display.sync(Display.isVisible() ? 120 : 10);
                }
                return;
            }
            var capture = verify(vk);
            int initialFormat = FrameMetrics.surfaceFormat;
            long created = FrameMetrics.pipelines;
            if (args.length > 0) writeCapture(capture, Path.of(args[0]));
            Display.setDisplayMode(new DisplayMode(512, 352));
            Display.setVSyncEnabled(false);
            verify(vk);
            if (FrameMetrics.ENABLED && initialFormat == FrameMetrics.surfaceFormat && created != FrameMetrics.pipelines)
                throw new AssertionError("Compatible preview pipeline recreated on resize");
            Display.setFullscreen(true);
            verify(vk);
            Display.setFullscreen(false);
            Display.setVSyncEnabled(true);
            verify(vk);
            if (Display.getWidth() != 512 || Display.getHeight() != 352) throw new AssertionError("Window size not restored");
        } finally {
            Display.destroy();
        }
        if (Display.isCreated() || Display.isCurrent() || Display.isVisible()) throw new AssertionError("Session leaked");
        try {
            long before = FrameMetrics.pipelines;
            verify((VulkanRenderer) Display.create(new PixelFormat(), RendererMode.AUTO));
            if (FrameMetrics.ENABLED && FrameMetrics.pipelines <= before)
                throw new AssertionError("New device must create its own pipeline");
        } finally {
            Display.destroy();
        }
        System.out.println("Vulkan rendering, readback, fullscreen, VSync and recreation passed");
    }

    private static void writeCapture(VulkanRenderer.Capture frame, Path path) throws Exception {
        var image = new BufferedImage(frame.width(), frame.height(), BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < frame.height(); y++)
            for (int x = 0; x < frame.width(); x++) image.setRGB(x, y, pixel(frame, x, y));
        Files.createDirectories(path.getParent());
        if (!ImageIO.write(image, "png", path.toFile())) throw new AssertionError("Missing PNG writer");
    }

    private static VulkanRenderer.Capture verify(VulkanRenderer vk) throws Exception {
        for (int i = 0; i < 8; i++) Display.update();
        Display.swapBuffers();
        var frame = vk.captureFrame();
        if (frame == null || frame.width() != Display.getFramebufferWidth() || frame.height() != Display.getFramebufferHeight())
            throw new AssertionError("Unexpected capture extent");
        int w = frame.width(), h = frame.height();
        int center = pixel(frame, w / 2, h / 2);
        int corner = pixel(frame, 2, 2);
        System.out.printf("Vulkan %dx%d center #%06x background #%06x%n", w, h, center, corner);
        for (int shift = 0; shift < 24; shift += 8) {
            if (((center >> shift) & 255) - ((corner >> shift) & 255) < 45) throw new AssertionError("Missing triangle");
        }
        // Three distinct interpolated colors also catch swapped channels and inverted viewports.
        dominant(pixel(frame, w / 2, h / 5), 16);
        dominant(pixel(frame, w / 5, h * 4 / 5), 8);
        dominant(pixel(frame, w * 4 / 5, h * 4 / 5), 0);
        return frame;
    }

    private static void dominant(int rgb, int shift) {
        for (int i = 0; i < 24; i += 8) {
            if (i != shift && ((rgb >> shift) & 255) <= ((rgb >> i) & 255) + 30)
                throw new AssertionError("Unexpected triangle color " + Integer.toHexString(rgb));
        }
    }

    private static int pixel(VulkanRenderer.Capture frame, int x, int y) {
        int i = (x + y * frame.width()) * 4;
        byte[] p = frame.pixels();
        int red = p[i + (frame.bgra() ? 2 : 0)] & 255, blue = p[i + (frame.bgra() ? 0 : 2)] & 255;
        return (red << 16) | ((p[i + 1] & 255) << 8) | blue;
    }
}
