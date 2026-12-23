#import <Foundation/Foundation.h>
#import <Metal/Metal.h>
#import <simd/simd.h>

// The Vulkan owner keeps all exported objects alive through the final GPU signal.
@interface RayScene : NSObject
@property(strong) id<MTLCommandQueue> queue;
@property(strong) id<MTLComputePipelineState> pipeline;
@property(strong) id<MTLCommandBuffer> last;
@property(atomic) BOOL failed;
@end
@implementation RayScene
@end

@interface RayTop : NSObject
@property(strong) id<MTLAccelerationStructure> structure;
@property(strong) NSArray<id<MTLAccelerationStructure>> *children;
@end
@implementation RayTop
@end

void *createScene(void *device, const char *source) {
    @autoreleasepool {
        id<MTLDevice> gpu = (__bridge id<MTLDevice>)device;
        if (!gpu.supportsRaytracing) return NULL;
        RayScene *state = [RayScene new];
        state.queue = [gpu newCommandQueue];
        NSError *error = nil;
        id<MTLLibrary> library = [gpu newLibraryWithSource:[NSString stringWithUTF8String:source]
                                                options:nil error:&error];
        if (!library) { NSLog(@"%@", error); return NULL; }
        state.pipeline = [gpu newComputePipelineStateWithFunction:[library newFunctionWithName:@"trace"] error:&error];
        if (!state.queue || !state.pipeline) { NSLog(@"%@", error); return NULL; }
        return (__bridge_retained void *)state;
    }
}

// The queue is shared by builds and traces. Retained command buffers own the transient inputs and scratch.
static id<MTLAccelerationStructure> build(RayScene *state, MTLAccelerationStructureDescriptor *desc) {
    id<MTLDevice> gpu = state.queue.device;
    MTLAccelerationStructureSizes sizes = [gpu accelerationStructureSizesWithDescriptor:desc];
    id<MTLAccelerationStructure> result = [gpu newAccelerationStructureWithSize:sizes.accelerationStructureSize];
    id<MTLBuffer> scratch = [gpu newBufferWithLength:MAX(1, sizes.buildScratchBufferSize)
                                           options:MTLResourceStorageModePrivate];
    id<MTLCommandBuffer> cmd = [state.queue commandBuffer];
    id<MTLAccelerationStructureCommandEncoder> encoder = [cmd accelerationStructureCommandEncoder];
    if (!result || !scratch || !encoder) return nil;
    [encoder buildAccelerationStructure:result descriptor:desc scratchBuffer:scratch scratchBufferOffset:0];
    [encoder endEncoding];
    __weak RayScene *owner = state;
    [cmd addCompletedHandler:^(id<MTLCommandBuffer> buffer) {
        if (buffer.status == MTLCommandBufferStatusError) {
            owner.failed = YES;
            NSLog(@"Metal acceleration structure build failed: %@", buffer.error);
        }
    }];
    state.last = cmd;
    [cmd commit];
    return result;
}

void *buildBottom(void *handle, const float *vertices, uint32_t count) {
    @autoreleasepool {
        RayScene *state = (__bridge RayScene *)handle;
        MTLAccelerationStructureTriangleGeometryDescriptor *triangle =
            [MTLAccelerationStructureTriangleGeometryDescriptor descriptor];
        triangle.vertexBuffer = [state.queue.device newBufferWithBytes:vertices length:9UL * count * sizeof(float)
                                                             options:MTLResourceStorageModeShared];
        if (!triangle.vertexBuffer) return NULL;
        triangle.vertexFormat = MTLAttributeFormatFloat3;
        triangle.vertexStride = 3 * sizeof(float);
        triangle.triangleCount = count;
        triangle.opaque = YES;
        MTLPrimitiveAccelerationStructureDescriptor *desc = [MTLPrimitiveAccelerationStructureDescriptor descriptor];
        desc.geometryDescriptors = @[triangle];
        return (__bridge_retained void *)build(state, desc);
    }
}

void *buildTop(void *handle, void *const *parts, const int32_t *offsets, uint32_t count) {
    @autoreleasepool {
        RayScene *state = (__bridge RayScene *)handle;
        RayTop *top = [RayTop new];
        NSMutableArray *children = [NSMutableArray arrayWithCapacity:count];
        MTLInstanceAccelerationStructureDescriptor *desc = [MTLInstanceAccelerationStructureDescriptor descriptor];
        desc.instanceCount = count;
        desc.instanceDescriptorBuffer = [state.queue.device newBufferWithLength:count * sizeof(MTLAccelerationStructureInstanceDescriptor)
                                                                     options:MTLResourceStorageModeShared];
        if (!desc.instanceDescriptorBuffer) return NULL;
        MTLAccelerationStructureInstanceDescriptor *items = desc.instanceDescriptorBuffer.contents;
        for (uint32_t i = 0; i < count; i++) {
            [children addObject:(__bridge id<MTLAccelerationStructure>)parts[i]];
            items[i] = (MTLAccelerationStructureInstanceDescriptor){0};
            items[i].accelerationStructureIndex = i;
            items[i].mask = 255;
            for (int axis = 0; axis < 3; axis++) {
                items[i].transformationMatrix.columns[axis].elements[axis] = 1;
                items[i].transformationMatrix.columns[3].elements[axis] = offsets[3*i + axis];
            }
        }
        top.children = children;
        desc.instancedAccelerationStructures = children;
        top.structure = build(state, desc);
        if (!top.structure) return NULL;
        return (__bridge_retained void *)top;
    }
}

void releaseStructure(void *handle) {
    @autoreleasepool { (void)CFBridgingRelease(handle); }
}

int traceScene(void *handle, void *generation, void *input, void *output, void *timeline, uint64_t ready,
               uint32_t terrain, uint32_t solids, float x, float y, float z,
               void *water, void *reflections, float eyeX, float eyeY, float eyeZ) {
    @autoreleasepool {
        RayScene *state = (__bridge RayScene *)handle;
        RayTop *top = (__bridge RayTop *)generation;
        id<MTLTexture> src = (__bridge id<MTLTexture>)input;
        id<MTLTexture> dst = (__bridge id<MTLTexture>)output;
        id<MTLSharedEvent> event = (__bridge id<MTLSharedEvent>)timeline;
        id<MTLDevice> gpu = state.queue.device;
        // MTLEvent.device is nil for a cross-device MTLSharedEvent.
        BOOL shadow = terrain >= 256;
        id<MTLTexture> positions = (__bridge id<MTLTexture>)water;
        id<MTLTexture> hits = (__bridge id<MTLTexture>)reflections;
        if (positions && (positions.device != gpu || hits.device != gpu ||
                positions.width != src.width || positions.height != src.height ||
                hits.width != src.width || hits.height != src.height ||
                positions.pixelFormat != MTLPixelFormatRGBA32Float || hits.pixelFormat != MTLPixelFormatR32Float ||
                !(positions.usage & MTLTextureUsageShaderRead) || !(hits.usage & MTLTextureUsageShaderWrite))) return 0;
        if (state.failed || src.device != gpu || dst.device != gpu || !event || (event.device && event.device != gpu) ||
            (shadow ? (src.width+1)/2 : src.width) != dst.width ||
            (shadow ? (src.height+1)/2 : src.height) != dst.height ||
            src.pixelFormat != MTLPixelFormatRGBA32Float || dst.pixelFormat != ((terrain & 1024u) ? MTLPixelFormatRGBA32Float : MTLPixelFormatR32Float) ||
            !(src.usage & MTLTextureUsageShaderRead) || !(dst.usage & MTLTextureUsageShaderWrite)) {
            NSLog(@"queue %@ src %@ dst %@ event %@ (%@)", gpu, src, dst, event, event.device);
            return 0;
        }

        id<MTLCommandBuffer> cmd = [state.queue commandBuffer];
        [cmd encodeWaitForEvent:event value:ready];
        id<MTLComputeCommandEncoder> compute = [cmd computeCommandEncoder];
        if (!compute) return 0;
        [compute setComputePipelineState:state.pipeline];
        for (id<MTLAccelerationStructure> child in top.children) [compute useResource:child usage:MTLResourceUsageRead];
        [compute setAccelerationStructure:top.structure atBufferIndex:0];
        struct { uint32_t sequence, solids; float x, y, z, eyeX, eyeY, eyeZ; } params = {terrain, solids, x, y, z, eyeX, eyeY, eyeZ};
        [compute setBytes:&params length:sizeof(params) atIndex:1];
        [compute setTexture:src atIndex:0];
        [compute setTexture:dst atIndex:1];
        if (positions) {
            [compute setTexture:positions atIndex:2];
            [compute setTexture:hits atIndex:3];
        }
        [compute dispatchThreadgroups:MTLSizeMake((dst.width+7)/8, (dst.height+7)/8, 1)
                threadsPerThreadgroup:MTLSizeMake(8,8,1)];
        [compute endEncoding];
        [cmd encodeSignalEvent:event value:ready + 1];
        __weak RayScene *owner = state;
        [cmd addCompletedHandler:^(id<MTLCommandBuffer> buffer) {
            if (buffer.status == MTLCommandBufferStatusError) {
                owner.failed = YES;
                NSLog(@"Metal ray submission failed: %@", buffer.error);
                // A failed command cannot satisfy Vulkan's outstanding GPU wait.
                if (event.signaledValue < ready + 1) event.signaledValue = ready + 1;
            }
        }];
        state.last = cmd;
        [cmd commit];
        return 1;
    }
}

int destroyScene(void *handle) {
    @autoreleasepool {
        RayScene *state = (__bridge_transfer RayScene *)handle;
        [state.last waitUntilCompleted];
        return !state.failed;
    }
}
