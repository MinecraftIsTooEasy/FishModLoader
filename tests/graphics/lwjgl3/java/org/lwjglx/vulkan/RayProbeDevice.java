package org.lwjglx.vulkan;

import org.lwjgl.system.MemoryStack;
import org.lwjgl.util.vma.VmaAllocatorCreateInfo;
import org.lwjgl.util.vma.VmaVulkanFunctions;
import org.lwjgl.vulkan.*;

import java.nio.ByteBuffer;
import java.util.HashSet;
import java.util.Set;

import static org.lwjgl.util.vma.Vma.*;
import static org.lwjgl.vulkan.EXTMetalObjects.*;
import static org.lwjgl.vulkan.KHRAccelerationStructure.VK_KHR_ACCELERATION_STRUCTURE_EXTENSION_NAME;
import static org.lwjgl.vulkan.KHRDeferredHostOperations.VK_KHR_DEFERRED_HOST_OPERATIONS_EXTENSION_NAME;
import static org.lwjgl.vulkan.KHRPortabilityEnumeration.*;
import static org.lwjgl.vulkan.KHRPortabilitySubset.VK_KHR_PORTABILITY_SUBSET_EXTENSION_NAME;
import static org.lwjgl.vulkan.KHRRayQuery.VK_KHR_RAY_QUERY_EXTENSION_NAME;
import static org.lwjgl.vulkan.VK14.*;
import static org.lwjglx.vulkan.VulkanContext.check;

/** Separate instance, no SDL surface or changes to client device selection. */
final class RayProbeDevice implements AutoCloseable {
    private static final Set<String> KHR = Set.of(VK_KHR_ACCELERATION_STRUCTURE_EXTENSION_NAME,
            VK_KHR_DEFERRED_HOST_OPERATIONS_EXTENSION_NAME, VK_KHR_RAY_QUERY_EXTENSION_NAME);
    final VulkanContext vk = new VulkanContext();
    private VkInstance instance;
    final boolean metal;

    RayProbeDevice(boolean metal) { this.metal = metal; }

    boolean open() {
        try (var stack = MemoryStack.stackPush()) {
            var app = VkApplicationInfo.calloc(stack).sType$Default().apiVersion(VK_API_VERSION_1_4);
            var info = VkInstanceCreateInfo.calloc(stack).sType$Default().pApplicationInfo(app);
            var count = stack.ints(0);
            check(vkEnumerateInstanceExtensionProperties((ByteBuffer)null, count, null), "Count instance extensions");
            var available = VkExtensionProperties.malloc(count.get(0), stack);
            check(vkEnumerateInstanceExtensionProperties((ByteBuffer)null, count, available), "List instance extensions");
            if (available.stream().anyMatch(e -> e.extensionNameString().equals(VK_KHR_PORTABILITY_ENUMERATION_EXTENSION_NAME)))
                info.flags(VK_INSTANCE_CREATE_ENUMERATE_PORTABILITY_BIT_KHR)
                    .ppEnabledExtensionNames(stack.pointers(stack.UTF8(VK_KHR_PORTABILITY_ENUMERATION_EXTENSION_NAME)));
            if (metal) info.pNext(export(stack, VK_EXPORT_METAL_OBJECT_TYPE_METAL_DEVICE_BIT_EXT));
            var ptr = stack.mallocPointer(1);
            check(vkCreateInstance(info, null, ptr), "Create probe instance");
            instance = new VkInstance(ptr.get(0), info);
            check(vkEnumeratePhysicalDevices(instance, count, null), "Count devices");
            if (count.get(0) == 0) throw new IllegalStateException("No Vulkan devices");
            var devices = stack.mallocPointer(count.get(0));
            check(vkEnumeratePhysicalDevices(instance, count, devices), "Get devices");
            for (int i = 0; i < count.get(0); i++) inspect(new VkPhysicalDevice(devices.get(i), instance));
            return vk.device != null;
        }
    }

    static long export(MemoryStack stack, int type) {
        return VkExportMetalObjectCreateInfoEXT.calloc(stack).sType$Default().exportObjectType(type).address();
    }

    private void inspect(VkPhysicalDevice gpu) {
        try (var stack = MemoryStack.stackPush()) {
            var props = VkPhysicalDeviceProperties.malloc(stack);
            vkGetPhysicalDeviceProperties(gpu, props);
            String name = props.deviceNameString();
            if (props.apiVersion() < VK_API_VERSION_1_4) {
                System.out.println(name + " below Vulkan 1.4");
                return;
            }
            var count = stack.ints(0);
            check(vkEnumerateDeviceExtensionProperties(gpu, (ByteBuffer)null, count, null), "Count extensions");
            var available = new HashSet<String>();
            try (var list = VkExtensionProperties.malloc(count.get(0))) {
                check(vkEnumerateDeviceExtensionProperties(gpu, (ByteBuffer)null, count, list), "Get extensions");
                for (var ext : list) available.add(ext.extensionNameString());
            }
            vkGetPhysicalDeviceQueueFamilyProperties(gpu, count, null);
            var families = VkQueueFamilyProperties.malloc(count.get(0), stack);
            vkGetPhysicalDeviceQueueFamilyProperties(gpu, count, families);
            int family = -1;
            int flags = VK_QUEUE_GRAPHICS_BIT | VK_QUEUE_COMPUTE_BIT;
            for (int i = 0; i < families.capacity(); i++)
                if ((families.get(i).queueFlags() & flags) == flags) { family = i; break; }

            var missing = new HashSet<>(KHR);
            missing.removeAll(available);
            var address = VkPhysicalDeviceBufferDeviceAddressFeatures.calloc(stack).sType$Default();
            var accel = VkPhysicalDeviceAccelerationStructureFeaturesKHR.calloc(stack).sType$Default();
            var query = VkPhysicalDeviceRayQueryFeaturesKHR.calloc(stack).sType$Default();
            var timeline = VkPhysicalDeviceTimelineSemaphoreFeatures.calloc(stack).sType$Default();
            var sync = VkPhysicalDeviceVulkan13Features.calloc(stack).sType$Default();
            var features = VkPhysicalDeviceFeatures2.calloc(stack).sType$Default().pNext(sync).pNext(timeline).pNext(address);
            if (missing.isEmpty()) features.pNext(accel).pNext(query);
            vkGetPhysicalDeviceFeatures2(gpu, features);
            boolean objects = available.contains(VK_EXT_METAL_OBJECTS_EXTENSION_NAME);
            System.out.printf("%s queue=%d sync2=%b maintenance4=%b timeline=%b metalObjects=%b BDA=%b AS=%b rayQuery=%b missing=%s%n",
                    name, family, sync.synchronization2(), sync.maintenance4(), timeline.timelineSemaphore(), objects, address.bufferDeviceAddress(),
                    accel.accelerationStructure(), query.rayQuery(), missing);
            if (vk.device != null || family < 0 || !sync.synchronization2() || !sync.maintenance4()) return;
            if (metal ? !objects || !timeline.timelineSemaphore() :
                    !missing.isEmpty() || !address.bufferDeviceAddress() || !accel.accelerationStructure() || !query.rayQuery()) return;

            var extensions = stack.mallocPointer(4);
            if (available.contains(VK_KHR_PORTABILITY_SUBSET_EXTENSION_NAME))
                extensions.put(stack.UTF8(VK_KHR_PORTABILITY_SUBSET_EXTENSION_NAME));
            var queues = VkDeviceQueueCreateInfo.calloc(1, stack);
            queues.get(0).sType$Default().queueFamilyIndex(family).pQueuePriorities(stack.floats(1));
            var create = VkDeviceCreateInfo.calloc(stack).sType$Default().pQueueCreateInfos(queues)
                    .pNext(VkPhysicalDeviceVulkan13Features.calloc(stack).sType$Default().synchronization2(true).maintenance4(true));
            if (metal) {
                extensions.put(stack.UTF8(VK_EXT_METAL_OBJECTS_EXTENSION_NAME));
                create.pNext(VkPhysicalDeviceTimelineSemaphoreFeatures.calloc(stack).sType$Default().timelineSemaphore(true));
            } else {
                for (var id : KHR) extensions.put(stack.UTF8(id));
                create.pNext(VkPhysicalDeviceBufferDeviceAddressFeatures.calloc(stack).sType$Default().bufferDeviceAddress(true))
                        .pNext(VkPhysicalDeviceAccelerationStructureFeaturesKHR.calloc(stack).sType$Default().accelerationStructure(true))
                        .pNext(VkPhysicalDeviceRayQueryFeaturesKHR.calloc(stack).sType$Default().rayQuery(true));
            }
            create.ppEnabledExtensionNames(extensions.flip());
            var ptr = stack.mallocPointer(1);
            int result = vkCreateDevice(gpu, create, null, ptr);
            if (result != VK_SUCCESS) {
                System.out.println(name + " rejected, vkCreateDevice returned " + result);
                return;
            }
            System.out.println("Native ray probe on " + name + (metal ? " via Metal" : " via KHR Ray Query"));
            vk.device = new VkDevice(ptr.get(0), gpu, create);
            vk.physical = gpu;
            vk.graphicsFamily = family;
            vkGetDeviceQueue(vk.device, family, 0, ptr);
            vk.graphics = new VkQueue(ptr.get(0), vk.device);
            var allocator = VmaAllocatorCreateInfo.calloc(stack).instance(instance).physicalDevice(gpu)
                    .device(vk.device).vulkanApiVersion(VK_API_VERSION_1_4)
                    .flags(metal ? 0 : VMA_ALLOCATOR_CREATE_BUFFER_DEVICE_ADDRESS_BIT)
                    .pVulkanFunctions(VmaVulkanFunctions.calloc(stack).set(instance, vk.device));
            check(vmaCreateAllocator(allocator, ptr), "Create probe allocator");
            vk.allocator = ptr.get(0);
        }
    }

    @Override public void close() {
        vk.close();
        if (instance != null) vkDestroyInstance(instance, null);
    }
}
