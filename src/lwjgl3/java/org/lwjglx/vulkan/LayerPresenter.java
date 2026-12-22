package org.lwjglx.vulkan;

// Adapted from FishMITE/FishLoader PR #5 (62e87ea), LayerPresenter.
import org.lwjglx.graphics.FrameMetrics;
import static org.lwjgl.sdl.SDLMetal.*;

import org.lwjgl.PointerBuffer;
import org.lwjgl.system.JNI;
import org.lwjgl.system.Library;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.system.SharedLibrary;
import org.lwjgl.system.libffi.FFICIF;
import org.lwjgl.system.libffi.FFIType;
import org.lwjgl.system.libffi.LibFFI;
import org.lwjgl.system.macosx.ObjCRuntime;
import org.lwjgl.vulkan.VkDevice;
import org.lwjgl.vulkan.VkImageCreateInfo;
import org.lwjgl.vulkan.VkImportMetalIOSurfaceInfoEXT;
import org.lwjgl.vulkan.VkMemoryAllocateInfo;
import org.lwjgl.vulkan.VkMemoryDedicatedAllocateInfo;
import org.lwjgl.vulkan.VkMemoryRequirements;
import org.lwjgl.vulkan.VkPhysicalDeviceMemoryProperties;

import java.nio.IntBuffer;
import java.nio.LongBuffer;
import java.util.ArrayDeque;
import java.util.concurrent.locks.LockSupport;

import static org.lwjgl.vulkan.VK10.*;

/** SDL Metal overlay. Only recycle a surface after its fence and the compositor have released it. */
final class LayerPresenter {
    private static final int BGRA = 0x42475241;
    private static final int COUNT = 8;
    // Objective-C / CoreFoundation / IOSurface entry points (resolved once)
    private static boolean resolved;
    private static long msgSend;
    private static long poolPush;
    private static long poolPop;
    private static long ioSurfaceCreate;
    private static long ioSurfaceIsInUse;
    private static long ioSurfaceSetValue;
    private static long kIOSurfaceColorSpace;
    private static long cfRelease;
    private static long cfDictionaryCreateMutable;
    private static long cfDictionarySetValue;
    private static long cfNumberCreate;
    private static long kCFTypeDictionaryKeyCallBacks;
    private static long kCFTypeDictionaryValueCallBacks;
    private static long[] surfaceKeys;
    private static long srgbPropertyList;
    private static long blackColor;
    private static long clsCATransaction;
    private static long clsCALayer;
    private static long selBegin;
    private static long selCommit;
    private static long selFlush;
    private static long selSetDisableActions;
    private static long selSetContents;
    private static long selNew;
    private static long selAddSublayer;
    private static long selRemoveFromSuperlayer;
    private static long selRelease;
    private static long selSetOpaque;
    private static long selSetBackgroundColor;
    private static long selSetAutoresizingMask;
    private static long selSetFrame;
    private static FFICIF rectCif;

    private final VkDevice device;
    private final long view, layer;
    private final int width, height;
    final long[] images = new long[COUNT];
    private final long[] memories = new long[COUNT], surfaces = new long[COUNT];
    private final boolean[] gpuBusy = new boolean[COUNT];
    private int shown = -1;
    private int next;
    private long waits, skips;
    private final ArrayDeque<long[]> pending = new ArrayDeque<>();

    private LayerPresenter(VkDevice device, long view, long layer, int width, int height) {
        this.device = device;
        this.view = view;
        this.layer = layer;
        this.width = width;
        this.height = height;
    }

    static void checkExtent(int width, int height) {
        // Reject oversized pools before allocating either of the two render targets.
        if ((width * 4L + 255) * height * (COUNT + 2) > (384L << 20))
            throw new IllegalStateException("IOSurface pool exceeds 384 MiB");
    }

    static LayerPresenter create(VkDevice device, long window, int width, int height) {
        resolve();
        long view = need(SDL_Metal_CreateView(window), "SDL Metal view");
        LayerPresenter presenter = null;
        try {
            long host = need(SDL_Metal_GetLayer(view), "SDL Metal layer");
            long pool = JNI.invokeP(poolPush);
            try {
                long sub = need(msgP(clsCALayer, selNew), "CALayer");
                presenter = new LayerPresenter(device, view, sub, width, height);
                JNI.invokePPPV(sub, selSetOpaque, 1L, msgSend);
                JNI.invokePPPV(sub, selSetBackgroundColor, blackColor, msgSend);
                JNI.invokePPPV(sub, selSetAutoresizingMask, 18L, msgSend);
                beginTransaction();
                JNI.invokePPPV(host, selAddSublayer, sub, msgSend);
                commitTransaction();
                presenter.updateFrame(window);
            } finally {
                JNI.invokePV(pool, poolPop);
            }
            for (int i = 0; i < COUNT; i++) presenter.createEntry(i);
            return presenter;
        } catch (Throwable failure) {
            if (presenter == null) SDL_Metal_DestroyView(view);
            else presenter.destroy();
            throw failure;
        }
    }

    private void createEntry(int i) {
        int w = width;
        int h = height;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkPhysicalDeviceMemoryProperties memProps = VkPhysicalDeviceMemoryProperties.malloc(stack);
            vkGetPhysicalDeviceMemoryProperties(device.getPhysicalDevice(), memProps);
            surfaces[i] = createSurface(w, h);
            VkImageCreateInfo info = VkImageCreateInfo.calloc(stack)
                    .sType(VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO)
                    .pNext(VkImportMetalIOSurfaceInfoEXT.calloc(stack).sType$Default().ioSurface(surfaces[i]).address())
                    .imageType(VK_IMAGE_TYPE_2D)
                    .format(VK_FORMAT_B8G8R8A8_UNORM)
                    .mipLevels(1)
                    .arrayLayers(1)
                    .samples(VK_SAMPLE_COUNT_1_BIT)
                    .tiling(VK_IMAGE_TILING_OPTIMAL)
                    .usage(VK_IMAGE_USAGE_TRANSFER_DST_BIT)
                    .sharingMode(VK_SHARING_MODE_EXCLUSIVE)
                    .initialLayout(VK_IMAGE_LAYOUT_UNDEFINED);
            info.extent().set(w, h, 1);
            LongBuffer pHandle = stack.mallocLong(1);
            VulkanContext.check(vkCreateImage(device, info, null, pHandle), "vkCreateImage (IOSurface)");
            images[i] = pHandle.get(0);
            VkMemoryRequirements req = VkMemoryRequirements.malloc(stack);
            vkGetImageMemoryRequirements(device, images[i], req);
            int type = memoryType(memProps, req.memoryTypeBits());
            // dedicated: MoltenVK then backs the image with the IOSurface only (no placement heap of the image size)
            VkMemoryAllocateInfo alloc = VkMemoryAllocateInfo.calloc(stack)
                    .sType(VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO)
                    .pNext(VkMemoryDedicatedAllocateInfo.calloc(stack).sType$Default().image(images[i]).address())
                    .allocationSize(req.size())
                    .memoryTypeIndex(type);
            VulkanContext.check(vkAllocateMemory(device, alloc, null, pHandle), "vkAllocateMemory (IOSurface image)");
            memories[i] = pHandle.get(0);
            VulkanContext.check(vkBindImageMemory(device, images[i], memories[i], 0L), "vkBindImageMemory (IOSurface image)");
        }
    }

    /** The layer covers the CAMetalLayer (bounds in points = the window's content size). */
    private void updateFrame(long window) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            IntBuffer ww = stack.mallocInt(1);
            IntBuffer wh = stack.mallocInt(1);
            if (!org.lwjgl.sdl.SDLVideo.SDL_GetWindowSize(window, ww, wh)) throw new IllegalStateException("Window size unavailable");
            long pool = JNI.invokeP(poolPush);
            try {
                beginTransaction();
                setRect(layer, selSetFrame, 0.0, 0.0, ww.get(0), wh.get(0));
                commitTransaction();
            } finally {
                JNI.invokePV(pool, poolPop);
            }
        }
    }

    int acquire() {
        long start = System.nanoTime();
        boolean waiting = false;
        do {
            publishCompleted();
            for (int n = 0; n < COUNT; n++) {
                int k = (next + n) % COUNT;
                if (!gpuBusy[k] && k != shown && !JNI.invokePZ(surfaces[k], ioSurfaceIsInUse)) {
                    next = k + 1;
                    return k;
                }
            }
            if (!waiting) {
                waits++;
                waiting = true;
            }
            LockSupport.parkNanos(20_000L);
        } while (System.nanoTime() - start < 1_000_000L);
        skips++;
        return -1;
    }

    /** The frame writing surface {@code k} was submitted with {@code fence}; it is published once the fence has signalled. */
    void submitted(int k, long fence) {
        gpuBusy[k] = true;
        pending.addLast(new long[]{k, fence, FrameMetrics.sceneStart, FrameMetrics.submission});
    }

    /** Publishes, in submission order, every submitted frame whose GPU work has completed (non-blocking). */
    void publishCompleted() {
        long[] head;
        while ((head = pending.peekFirst()) != null) {
            int status = vkGetFenceStatus(device, head[1]);
            if (status == VK_NOT_READY) return;
            VulkanContext.check(status, "Query IOSurface fence");
            pending.pollFirst();
            long start = FrameMetrics.DETAIL ? System.nanoTime() : 0;
            publish((int) head[0]);
            if (FrameMetrics.DETAIL) FrameMetrics.present += System.nanoTime() - start;
            if (FrameMetrics.ENABLED) FrameMetrics.published(head[2], head[3]);
        }
    }

    private void publish(int k) {
        long pool = JNI.invokeP(poolPush);
        try {
            beginTransaction();
            JNI.invokePPPV(layer, selSetContents, surfaces[k], msgSend);
            commitTransaction();
        } finally {
            JNI.invokePV(pool, poolPop);
        }
        gpuBusy[k] = false;
        shown = k;
    }

    /** Releases everything; the device must be idle. The CAMetalLayer below becomes visible again (swapchain path). */
    void destroy() {
        if (FrameMetrics.ENABLED) System.out.println("IOSurface pool waits=" + waits + ", dropped=" + skips);
        long pool = JNI.invokeP(poolPush);
        try {
            beginTransaction();
            JNI.invokePPPV(layer, selSetContents, 0L, msgSend);
            JNI.invokePPP(layer, selRemoveFromSuperlayer, msgSend);
            commitTransaction();
            JNI.invokePPP(layer, selRelease, msgSend);
        } finally {
            JNI.invokePV(pool, poolPop);
        }
        releaseSurfaces();
        SDL_Metal_DestroyView(view);
    }

    private void releaseSurfaces() {
        pending.clear();
        for (int i = 0; i < images.length; i++) {
            if (images[i] != 0L) {
                vkDestroyImage(device, images[i], null);
            }
            if (memories[i] != 0L) {
                vkFreeMemory(device, memories[i], null);
            }
            if (surfaces[i] != 0L) {
                JNI.invokePV(surfaces[i], cfRelease);
            }
        }
    }

    private static int memoryType(VkPhysicalDeviceMemoryProperties props, int bits) {
        int any = -1;
        for (int i = 0; i < props.memoryTypeCount(); i++) {
            if ((bits & (1 << i)) == 0) {
                continue;
            }
            if ((props.memoryTypes(i).propertyFlags() & VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT) != 0) {
                return i;
            }
            if (any < 0) {
                any = i;
            }
        }
        if (any < 0) {
            throw new IllegalStateException("No memory type for an IOSurface image (bits 0x" + Integer.toHexString(bits) + ")");
        }
        return any;
    }

    // ---------------------------------------------------------------------------------------------------------
    // Objective-C / CoreFoundation glue
    // ---------------------------------------------------------------------------------------------------------

    private static long createSurface(int w, int h) {
        long dict = JNI.invokePPPP(0L, 0, kCFTypeDictionaryKeyCallBacks, kCFTypeDictionaryValueCallBacks, cfDictionaryCreateMutable);
        int[] values = {w, h, 4, BGRA};
        try (MemoryStack stack = MemoryStack.stackPush()) {
            for (int i = 0; i < values.length; i++) {
                long number = JNI.invokePPP(0L, 9 /* kCFNumberIntType */, MemoryUtil.memAddress(stack.ints(values[i])), cfNumberCreate);
                JNI.invokePPPV(dict, surfaceKeys[i], number, cfDictionarySetValue);
                JNI.invokePV(number, cfRelease);
            }
        }
        long surface = JNI.invokePP(dict, ioSurfaceCreate);
        JNI.invokePV(dict, cfRelease);
        if (surface == 0L) {
            throw new IllegalStateException("IOSurfaceCreate failed for " + w + "x" + h);
        }
        if (srgbPropertyList != 0L) {
            // the swapchain path tags the CAMetalLayer sRGB (VK_COLOR_SPACE_SRGB_NONLINEAR_KHR): same colours on wide-gamut displays
            JNI.invokePPPV(surface, kIOSurfaceColorSpace, srgbPropertyList, ioSurfaceSetValue);
        }
        return surface;
    }

    private static void beginTransaction() {
        JNI.invokePPP(clsCATransaction, selBegin, msgSend);
        JNI.invokePPPV(clsCATransaction, selSetDisableActions, 1L, msgSend);
    }

    // Flush nested AppKit transactions while the polling loop remains awake.
    private static void commitTransaction() {
        JNI.invokePPP(clsCATransaction, selCommit, msgSend);
        JNI.invokePPP(clsCATransaction, selFlush, msgSend);
    }

    private static long msgP(long receiver, long selector) {
        return JNI.invokePPP(receiver, selector, msgSend);
    }

    /** {@code objc_msgSend(receiver, selector, CGRect)} through libffi (CGRect = four doubles, a homogeneous aggregate on arm64). */
    private static void setRect(long receiver, long selector, double x, double y, double w, double h) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            PointerBuffer pReceiver = stack.pointers(receiver);
            PointerBuffer pSelector = stack.pointers(selector);
            long rect = MemoryUtil.memAddress(stack.doubles(x, y, w, h));
            PointerBuffer values = stack.pointers(pReceiver.address(), pSelector.address(), rect);
            LibFFI.ffi_call(rectCif, msgSend, null, values);
        }
    }

    private static synchronized void resolve() {
        if (resolved) {
            return;
        }
        SharedLibrary objc = ObjCRuntime.getLibrary();
        msgSend = need(objc.getFunctionAddress("objc_msgSend"), "objc_msgSend");
        poolPush = need(objc.getFunctionAddress("objc_autoreleasePoolPush"), "objc_autoreleasePoolPush");
        poolPop = need(objc.getFunctionAddress("objc_autoreleasePoolPop"), "objc_autoreleasePoolPop");
        SharedLibrary io = Library.loadNative(LayerPresenter.class, "org.lwjgl", "/System/Library/Frameworks/IOSurface.framework/IOSurface");
        SharedLibrary cf = Library.loadNative(LayerPresenter.class, "org.lwjgl", "/System/Library/Frameworks/CoreFoundation.framework/CoreFoundation");
        SharedLibrary cg = Library.loadNative(LayerPresenter.class, "org.lwjgl", "/System/Library/Frameworks/CoreGraphics.framework/CoreGraphics");
        Library.loadNative(LayerPresenter.class, "org.lwjgl", "/System/Library/Frameworks/QuartzCore.framework/QuartzCore"); // CALayer, CATransaction
        ioSurfaceCreate = need(io.getFunctionAddress("IOSurfaceCreate"), "IOSurfaceCreate");
        ioSurfaceIsInUse = need(io.getFunctionAddress("IOSurfaceIsInUse"), "IOSurfaceIsInUse");
        ioSurfaceSetValue = need(io.getFunctionAddress("IOSurfaceSetValue"), "IOSurfaceSetValue");
        String[] keys = {"kIOSurfaceWidth", "kIOSurfaceHeight", "kIOSurfaceBytesPerElement", "kIOSurfacePixelFormat"};
        surfaceKeys = new long[keys.length];
        for (int i = 0; i < keys.length; i++) {
            surfaceKeys[i] = MemoryUtil.memGetAddress(need(io.getFunctionAddress(keys[i]), keys[i]));
        }
        kIOSurfaceColorSpace = MemoryUtil.memGetAddress(need(io.getFunctionAddress("kIOSurfaceColorSpace"), "kIOSurfaceColorSpace"));
        cfRelease = need(cf.getFunctionAddress("CFRelease"), "CFRelease");
        cfDictionaryCreateMutable = need(cf.getFunctionAddress("CFDictionaryCreateMutable"), "CFDictionaryCreateMutable");
        cfDictionarySetValue = need(cf.getFunctionAddress("CFDictionarySetValue"), "CFDictionarySetValue");
        cfNumberCreate = need(cf.getFunctionAddress("CFNumberCreate"), "CFNumberCreate");
        kCFTypeDictionaryKeyCallBacks = need(cf.getFunctionAddress("kCFTypeDictionaryKeyCallBacks"), "kCFTypeDictionaryKeyCallBacks");
        kCFTypeDictionaryValueCallBacks = need(cf.getFunctionAddress("kCFTypeDictionaryValueCallBacks"), "kCFTypeDictionaryValueCallBacks");
        long srgbName = MemoryUtil.memGetAddress(need(cg.getFunctionAddress("kCGColorSpaceSRGB"), "kCGColorSpaceSRGB"));
        long srgb = JNI.invokePP(srgbName, need(cg.getFunctionAddress("CGColorSpaceCreateWithName"), "CGColorSpaceCreateWithName"));
        srgbPropertyList = srgb == 0L ? 0L : JNI.invokePP(srgb, need(cg.getFunctionAddress("CGColorSpaceCopyPropertyList"), "CGColorSpaceCopyPropertyList"));
        if (srgb != 0) JNI.invokePV(srgb, cfRelease);
        long blackName = MemoryUtil.memGetAddress(need(cg.getFunctionAddress("kCGColorBlack"), "kCGColorBlack"));
        blackColor = JNI.invokePP(blackName, need(cg.getFunctionAddress("CGColorGetConstantColor"), "CGColorGetConstantColor"));
        clsCATransaction = need(ObjCRuntime.objc_getClass("CATransaction"), "CATransaction");
        clsCALayer = need(ObjCRuntime.objc_getClass("CALayer"), "CALayer");
        selBegin = ObjCRuntime.sel_getUid("begin");
        selCommit = ObjCRuntime.sel_getUid("commit");
        selFlush = ObjCRuntime.sel_getUid("flush");
        selSetDisableActions = ObjCRuntime.sel_getUid("setDisableActions:");
        selSetContents = ObjCRuntime.sel_getUid("setContents:");
        selNew = ObjCRuntime.sel_getUid("new");
        selAddSublayer = ObjCRuntime.sel_getUid("addSublayer:");
        selRemoveFromSuperlayer = ObjCRuntime.sel_getUid("removeFromSuperlayer");
        selRelease = ObjCRuntime.sel_getUid("release");
        selSetOpaque = ObjCRuntime.sel_getUid("setOpaque:");
        selSetBackgroundColor = ObjCRuntime.sel_getUid("setBackgroundColor:");
        selSetAutoresizingMask = ObjCRuntime.sel_getUid("setAutoresizingMask:");
        selSetFrame = ObjCRuntime.sel_getUid("setFrame:");

        // libffi call interface for (id, SEL, CGRect) -> void; allocated once for the process lifetime
        FFIType rect = FFIType.calloc().type((short) LibFFI.FFI_TYPE_STRUCT);
        PointerBuffer elements = MemoryUtil.memAllocPointer(5);
        for (int i = 0; i < 4; i++) {
            elements.put(i, LibFFI.ffi_type_double);
        }
        elements.put(4, 0L);
        rect.elements(elements);
        PointerBuffer args = MemoryUtil.memAllocPointer(3);
        args.put(0, LibFFI.ffi_type_pointer).put(1, LibFFI.ffi_type_pointer).put(2, rect);
        rectCif = FFICIF.calloc();
        int status = LibFFI.ffi_prep_cif(rectCif, LibFFI.FFI_DEFAULT_ABI, LibFFI.ffi_type_void, args);
        if (status != LibFFI.FFI_OK) {
            throw new IllegalStateException("ffi_prep_cif(CGRect) failed: " + status);
        }
        resolved = true;
    }

    private static long need(long address, String what) {
        if (address == 0L) {
            throw new IllegalStateException(what + " not found");
        }
        return address;
    }
}
