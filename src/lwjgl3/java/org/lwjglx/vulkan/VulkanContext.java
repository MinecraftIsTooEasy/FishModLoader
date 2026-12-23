package org.lwjglx.vulkan;

import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.SharedLibrary;
import org.lwjgl.util.vma.VmaAllocatorCreateInfo;
import org.lwjgl.util.vma.VmaVulkanFunctions;
import org.lwjgl.vulkan.*;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

import static org.lwjgl.sdl.SDLError.SDL_GetError;
import static org.lwjgl.sdl.SDLVulkan.*;
import static org.lwjgl.util.vma.Vma.*;
import static org.lwjgl.vulkan.EXTDebugUtils.*;
import static org.lwjgl.vulkan.KHRPortabilityEnumeration.*;
import static org.lwjgl.vulkan.KHRPortabilitySubset.VK_KHR_PORTABILITY_SUBSET_EXTENSION_NAME;
import static org.lwjgl.vulkan.KHRSurface.*;
import static org.lwjgl.vulkan.KHRSwapchain.VK_KHR_SWAPCHAIN_EXTENSION_NAME;
import static org.lwjgl.vulkan.VK14.*;

/** Owns the SDL Vulkan library reference, instance, surface and logical device, in that order. */
final class VulkanContext implements AutoCloseable {
    private static final boolean VALIDATE = Boolean.getBoolean("fish.vulkan.validation");
    private VkDebugUtilsMessengerCallbackEXT callback;
    private long messenger;
    private volatile boolean validationError;
    private boolean loaded;
    boolean nativeRays;
    boolean metalObjects, supportsMetal, supportsBatch, supportsGrid, supportsCompute;
    int maxBatch, vertexAlignment;
    private static final String MODE = System.getProperty("fish.rt.mode", "").strip();
    static final boolean NATIVE_WATER = "native-water".equalsIgnoreCase(MODE) || "native-gi".equalsIgnoreCase(MODE);
    private static final boolean NATIVE = ("native".equalsIgnoreCase(MODE) || NATIVE_WATER)
            && Boolean.getBoolean("fish.rt.nativeActive");
    private static final List<String> RAY_EXTENSIONS = List.of("VK_KHR_acceleration_structure",
            "VK_KHR_deferred_host_operations", "VK_KHR_ray_query");
    static final boolean QUALITY = "quality".equalsIgnoreCase(MODE);
    static final boolean GI = QUALITY || "gi".equalsIgnoreCase(MODE) || "native-gi".equalsIgnoreCase(MODE);
    static final boolean BATCH = Boolean.getBoolean("fish.vulkan.terrainBatch");
    static final boolean MAC = org.lwjgl.system.Platform.get() == org.lwjgl.system.Platform.MACOSX;
    static final boolean LAYER = MAC && Boolean.getBoolean("fish.vulkan.macPresenter");
    static final boolean COPY = MAC && Boolean.getBoolean("fish.vulkan.offscreen");
    private VkInstance instance;
    long surface, allocator, timestampMask;
    double timestampPeriod;
    VkPhysicalDevice physical;
    VkDevice device;
    VkQueue graphics, presentation;
    int graphicsFamily, presentFamily, maxTextureSize;
    String adapter, version;

    static final class DeviceLost extends IllegalStateException {
        DeviceLost(String operation) { super(operation + " failed (VK_ERROR_DEVICE_LOST)"); }
    }

    static void check(int result, String operation) {
        if (result == VK_ERROR_DEVICE_LOST) throw new DeviceLost(operation);
        if (result != VK_SUCCESS) throw new IllegalStateException(operation + " failed (VkResult " + result + ")");
    }

    private static String version(int api) {
        return VK_API_VERSION_MAJOR(api) + "." + VK_API_VERSION_MINOR(api) + "." + VK_API_VERSION_PATCH(api);
    }

    void load() {
        // LWJGL extracts MoltenVK from the classifier JAR. SDL must use that very same library.
        var library = (SharedLibrary) VK.getFunctionProvider();
        if (!SDL_Vulkan_LoadLibrary(library.getPath()))
            throw new IllegalStateException("SDL_Vulkan_LoadLibrary: " + SDL_GetError());
        loaded = true;
        if (SDL_Vulkan_GetVkGetInstanceProcAddr() != library.getFunctionAddress("vkGetInstanceProcAddr"))
            throw new IllegalStateException("SDL and LWJGL loaded different Vulkan libraries");
        int api = VK.getInstanceVersionSupported();
        if (api < VK_API_VERSION_1_4) throw new IllegalStateException("Vulkan 1.4 required, loader reports " + version(api));
    }

    void create(long window) {
        try (var stack = MemoryStack.stackPush()) {
            var required = SDL_Vulkan_GetInstanceExtensions();
            if (required == null) throw new IllegalStateException("SDL instance extensions: " + SDL_GetError());
            var extensions = stack.mallocPointer(required.remaining() + 2).put(required);
            var count = stack.callocInt(1);
            check(vkEnumerateInstanceExtensionProperties((ByteBuffer) null, count, null), "Count instance extensions");
            var available = VkExtensionProperties.malloc(count.get(0), stack);
            check(vkEnumerateInstanceExtensionProperties((ByteBuffer) null, count, available), "List instance extensions");
            var app = VkApplicationInfo.calloc(stack).sType$Default().pApplicationName(stack.UTF8("FishLoader"))
                    .apiVersion(VK_API_VERSION_1_4);
            var info = VkInstanceCreateInfo.calloc(stack).sType$Default().pApplicationInfo(app);
            if (available.stream().anyMatch(e -> e.extensionNameString().equals(VK_KHR_PORTABILITY_ENUMERATION_EXTENSION_NAME))) {
                extensions.put(stack.UTF8(VK_KHR_PORTABILITY_ENUMERATION_EXTENSION_NAME));
                info.flags(VK_INSTANCE_CREATE_ENUMERATE_PORTABILITY_BIT_KHR);
            }
            VkDebugUtilsMessengerCreateInfoEXT debug = null;
            if (VALIDATE) {
                extensions.put(stack.UTF8(VK_EXT_DEBUG_UTILS_EXTENSION_NAME));
                info.ppEnabledLayerNames(stack.pointers(stack.UTF8("VK_LAYER_KHRONOS_validation")));
                callback = VkDebugUtilsMessengerCallbackEXT.create((severity, type, data, user) -> {
                    if ((severity & VK_DEBUG_UTILS_MESSAGE_SEVERITY_ERROR_BIT_EXT) != 0) validationError = true;
                    System.err.println("Vulkan validation: " + VkDebugUtilsMessengerCallbackDataEXT.create(data).pMessageString());
                    return VK_FALSE;
                });
                debug = VkDebugUtilsMessengerCreateInfoEXT.calloc(stack).sType$Default()
                        .messageType(VK_DEBUG_UTILS_MESSAGE_TYPE_GENERAL_BIT_EXT | VK_DEBUG_UTILS_MESSAGE_TYPE_VALIDATION_BIT_EXT
                                | VK_DEBUG_UTILS_MESSAGE_TYPE_PERFORMANCE_BIT_EXT)
                        .messageSeverity(VK_DEBUG_UTILS_MESSAGE_SEVERITY_WARNING_BIT_EXT | VK_DEBUG_UTILS_MESSAGE_SEVERITY_ERROR_BIT_EXT)
                        .pfnUserCallback(callback);
                info.pNext(debug);
            }
            if (MAC && NATIVE) info.pNext(VkExportMetalObjectCreateInfoEXT.calloc(stack).sType$Default()
                    .exportObjectType(EXTMetalObjects.VK_EXPORT_METAL_OBJECT_TYPE_METAL_DEVICE_BIT_EXT));
            info.ppEnabledExtensionNames(extensions.flip());
            var pointer = stack.mallocPointer(1);
            check(vkCreateInstance(info, null, pointer), "Create Vulkan 1.4 instance");
            instance = new VkInstance(pointer.get(0), info);
            var handle = stack.mallocLong(1);
            if (debug != null) {
                check(vkCreateDebugUtilsMessengerEXT(instance, debug, null, handle), "Enable Vulkan validation");
                messenger = handle.get(0);
                System.out.println("VK_LAYER_KHRONOS_validation enabled");
            }
            if (!SDL_Vulkan_CreateSurface(window, instance, null, handle))
                throw new IllegalStateException("SDL surface: " + SDL_GetError());
            surface = handle.get(0);
            check(vkEnumeratePhysicalDevices(instance, count, null), "Count GPUs");
            if (count.get(0) == 0) throw new IllegalStateException("No Vulkan devices detected");
            var devices = stack.mallocPointer(count.get(0));
            check(vkEnumeratePhysicalDevices(instance, count, devices), "List GPUs");
            var rejected = new ArrayList<String>();
            for (int i = 0; i < count.get(0); i++) {
                if (select(new VkPhysicalDevice(devices.get(i), instance), rejected)) return;
            }
            throw new IllegalStateException("No suitable Vulkan 1.4 device: " + rejected);
        }
    }

    private boolean select(VkPhysicalDevice gpu, List<String> rejected) {
        // An earlier physical device may have advertised optional features and failed creation.
        nativeRays = supportsMetal = metalObjects = false;
        maxBatch = 0;
        try (var stack = MemoryStack.stackPush()) {
            var properties = VkPhysicalDeviceProperties.malloc(stack);
            vkGetPhysicalDeviceProperties(gpu, properties);
            String name = properties.deviceNameString() + " " + version(properties.apiVersion());
            if (properties.apiVersion() < VK_API_VERSION_1_4) return reject(rejected, name, "requires 1.4");

            var features = VkPhysicalDeviceVulkan13Features.calloc(stack).sType$Default();
            var availableFeatures = VkPhysicalDeviceFeatures2.calloc(stack).sType$Default().pNext(features);
            vkGetPhysicalDeviceFeatures2(gpu, availableFeatures);
            if (!features.dynamicRendering() || !features.synchronization2())
                return reject(rejected, name, "missing dynamic rendering or synchronization2");

            // shaderc emits DemoteToHelperInvocation for the legacy alpha test's discard.
            if (!features.shaderDemoteToHelperInvocation())
                return reject(rejected, name, "missing shaderDemoteToHelperInvocation");

            var count = stack.callocInt(1);
            vkGetPhysicalDeviceQueueFamilyProperties(gpu, count, null);
            var families = VkQueueFamilyProperties.malloc(count.get(0), stack);
            vkGetPhysicalDeviceQueueFamilyProperties(gpu, count, families);
            int draw = -1, present = -1;
            var supported = stack.mallocInt(1);
            for (int i = 0; i < count.get(0); i++) {
                check(vkGetPhysicalDeviceSurfaceSupportKHR(gpu, i, surface, supported), "Check presentation");
                boolean canDraw = (families.get(i).queueFlags() & VK_QUEUE_GRAPHICS_BIT) != 0;
                boolean canPresent = supported.get(0) != 0;
                if (canDraw && canPresent) { draw = present = i; break; }
                if (canDraw) draw = i;
                if (canPresent) present = i;
            }
            if (draw < 0 || present < 0) return reject(rejected, name, "missing graphics or presentation queue");

            check(vkEnumerateDeviceExtensionProperties(gpu, (ByteBuffer) null, count, null), "Count device extensions");
            // Extension lists on desktop drivers can exceed the thread-local stack.
            var extensions = stack.mallocPointer(6);
            var missing = new ArrayList<>(RAY_EXTENSIONS);
            try (var available = VkExtensionProperties.malloc(count.get(0))) {
                check(vkEnumerateDeviceExtensionProperties(gpu, (ByteBuffer) null, count, available), "List device extensions");
                for (var ext : available) {
                    String id = ext.extensionNameString();
                    if (NATIVE) missing.remove(id);
                    if (id.equals("VK_EXT_metal_objects")) {
                        supportsMetal = true;
                        if (!LAYER) continue;
                        metalObjects = true;
                        extensions.put(stack.UTF8(id));
                    }
                    if (id.equals(VK_KHR_SWAPCHAIN_EXTENSION_NAME) || id.equals(VK_KHR_PORTABILITY_SUBSET_EXTENSION_NAME))
                        extensions.put(stack.UTF8(id));
                }
                if (available.stream().noneMatch(e -> e.extensionNameString().equals(VK_KHR_SWAPCHAIN_EXTENSION_NAME)))
                    return reject(rejected, name, "missing swapchain");
            }
            var queues = VkDeviceQueueCreateInfo.calloc(draw == present ? 1 : 2, stack);
            for (int i = 0; i < queues.capacity(); i++)
                queues.get(i).sType$Default().queueFamilyIndex(i == 0 ? draw : present).pQueuePriorities(stack.floats(1f));
            var enabled = VkPhysicalDeviceVulkan13Features.calloc(stack).sType$Default()
                    .dynamicRendering(true).synchronization2(true).shaderDemoteToHelperInvocation(true);
            var info = VkDeviceCreateInfo.calloc(stack).sType$Default().pNext(enabled)
                    .pQueueCreateInfos(queues);
            var core = availableFeatures.features();
            var limits = properties.limits();
            supportsGrid = limits.maxBoundDescriptorSets() >= 4 && limits.maxPerStageDescriptorStorageBuffers() >= 2
                    && limits.maxDescriptorSetStorageBuffers() >= 2
                    && Integer.toUnsignedLong(limits.maxStorageBufferRange()) >= TerrainLightingData.BYTES;
            supportsBatch = core.multiDrawIndirect() && core.drawIndirectFirstInstance()
                    && properties.limits().nonCoherentAtomSize() <= (8 << 20)
                    && Integer.toUnsignedLong(properties.limits().maxDrawIndirectCount()) > 1;
            supportsCompute = (NATIVE || GI || "compute".equalsIgnoreCase(MODE) || "water".equalsIgnoreCase(MODE))
                    && supportsGrid && core.independentBlend() && limits.maxColorAttachments() >= 4
                    && limits.maxPerStageDescriptorStorageImages() >= 2 && limits.maxDescriptorSetStorageImages() >= 2
                    && (families.get(draw).queueFlags() & VK_QUEUE_COMPUTE_BIT) != 0;
            var requested = VkPhysicalDeviceFeatures.calloc(stack).independentBlend(supportsCompute);
            if (supportsCompute) info.pEnabledFeatures(requested);
            if (BATCH && supportsBatch) {
                maxBatch = (int)Math.min(1024, Integer.toUnsignedLong(properties.limits().maxDrawIndirectCount()));
                vertexAlignment = (int)Math.max(VertexArrays.STRIDE, properties.limits().nonCoherentAtomSize());
                info.pEnabledFeatures(requested.multiDrawIndirect(true).drawIndirectFirstInstance(true));
            }
            int baseExtensions = extensions.position();
            if (NATIVE && supportsCompute && (!NATIVE_WATER || limits.maxBoundDescriptorSets() >= 5)) {
                var optional = VkPhysicalDeviceFeatures2.calloc(stack).sType$Default();
                if (MAC && supportsMetal && System.getProperty("fish.rt.metalLibrary") != null) {
                    var timeline = VkPhysicalDeviceTimelineSemaphoreFeatures.calloc(stack).sType$Default();
                    vkGetPhysicalDeviceFeatures2(gpu, optional.pNext(timeline));
                    if (timeline.timelineSemaphore()) {
                        if (!metalObjects) extensions.put(stack.UTF8("VK_EXT_metal_objects"));
                        info.pNext(timeline);
                        nativeRays = metalObjects = true;
                    }
                } else if (!MAC && missing.isEmpty()) {
                    var address = VkPhysicalDeviceBufferDeviceAddressFeatures.calloc(stack).sType$Default();
                    var acceleration = VkPhysicalDeviceAccelerationStructureFeaturesKHR.calloc(stack).sType$Default();
                    var query = VkPhysicalDeviceRayQueryFeaturesKHR.calloc(stack).sType$Default();
                    vkGetPhysicalDeviceFeatures2(gpu, optional.pNext(address).pNext(acceleration).pNext(query));
                    if (address.bufferDeviceAddress() && acceleration.accelerationStructure() && query.rayQuery()) {
                        for (String id : RAY_EXTENSIONS) extensions.put(stack.UTF8(id));
                        info.pNext(VkPhysicalDeviceBufferDeviceAddressFeatures.calloc(stack).sType$Default().bufferDeviceAddress(true))
                                .pNext(VkPhysicalDeviceAccelerationStructureFeaturesKHR.calloc(stack).sType$Default().accelerationStructure(true))
                                .pNext(VkPhysicalDeviceRayQueryFeaturesKHR.calloc(stack).sType$Default().rayQuery(true));
                        nativeRays = true;
                    }
                }
            }
            info.ppEnabledExtensionNames(extensions.flip());
            var pointer = stack.mallocPointer(1);
            int result = vkCreateDevice(gpu, info, null, pointer);
            if (nativeRays && result != VK_SUCCESS && result != VK_ERROR_DEVICE_LOST) {
                System.err.println("FishLoader native ray device creation failed (" + result + "), retrying without it");
                nativeRays = false;
                metalObjects = LAYER && supportsMetal;
                info.pNext(enabled.address()).ppEnabledExtensionNames(extensions.limit(baseExtensions));
                result = vkCreateDevice(gpu, info, null, pointer);
            }
            if (NATIVE && !nativeRays) System.err.println("FishLoader native rays unavailable on " + name
                    + ", using voxels. " + (NATIVE_WATER && limits.maxBoundDescriptorSets() < 5 ? "Need five descriptor sets" : MAC ? "Metal objects, timeline or bridge unavailable" : "Missing KHR features or " + missing));
            if (result == VK_ERROR_FEATURE_NOT_PRESENT && (maxBatch > 0 || supportsCompute)) {
                maxBatch = 0;
                supportsBatch = supportsCompute = false;
                info.pEnabledFeatures(null);
                result = vkCreateDevice(gpu, info, null, pointer);
            }
            if (result != VK_SUCCESS) return reject(rejected, name, "vkCreateDevice returned " + result);
            if (BATCH) System.out.println(maxBatch > 1 ? "FishLoader terrain batch limit " + maxBatch
                    : "FishLoader using individual terrain draws (indirect features or limits unavailable)");
            physical = gpu;
            device = new VkDevice(pointer.get(0), gpu, info);
            graphicsFamily = draw;
            int bits = families.get(draw).timestampValidBits();
            timestampMask = bits == 0 ? 0 : -1L >>> (64 - bits);
            timestampPeriod = properties.limits().timestampPeriod();
            System.out.println("Vulkan driver 0x%08x, timestamp bits %d".formatted(properties.driverVersion(), bits));
            presentFamily = present;
            vkGetDeviceQueue(device, draw, 0, pointer);
            graphics = new VkQueue(pointer.get(0), device);
            vkGetDeviceQueue(device, present, 0, pointer);
            presentation = new VkQueue(pointer.get(0), device);
            var allocatorInfo = VmaAllocatorCreateInfo.calloc(stack).instance(instance).physicalDevice(gpu)
                    .device(device).vulkanApiVersion(VK_API_VERSION_1_4)
                    .flags(nativeRays && !MAC ? VMA_ALLOCATOR_CREATE_BUFFER_DEVICE_ADDRESS_BIT : 0)
                    .pVulkanFunctions(VmaVulkanFunctions.calloc(stack).set(instance, device));
            check(vmaCreateAllocator(allocatorInfo, pointer), "Create VMA allocator");
            allocator = pointer.get(0);
            maxTextureSize = properties.limits().maxImageDimension2D();
            adapter = properties.deviceNameString();
            version = version(properties.apiVersion());
            return true;
        }
    }

    private static boolean reject(List<String> rejected, String name, String reason) {
        rejected.add(name + " (" + reason + ")");
        return false;
    }

    @Override public void close() {
        if (allocator != 0) vmaDestroyAllocator(allocator);
        if (device != null) vkDestroyDevice(device, null);
        if (surface != 0) SDL_Vulkan_DestroySurface(instance, surface, null);
        if (messenger != 0) vkDestroyDebugUtilsMessengerEXT(instance, messenger, null);
        if (instance != null) vkDestroyInstance(instance, null);
        if (callback != null) callback.free();
        if (loaded) SDL_Vulkan_UnloadLibrary();
        if (validationError) throw new AssertionError("Vulkan validation reported errors");
    }
}
