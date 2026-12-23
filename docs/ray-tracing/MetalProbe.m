// Standalone Metal smoke test. No window, game data or Vulkan device required.
#import <Foundation/Foundation.h>
#import <Metal/Metal.h>
#include <math.h>

int main(void) {
    @autoreleasepool {
        id<MTLDevice> gpu = MTLCreateSystemDefaultDevice();
        if (!gpu) { fprintf(stderr, "No Metal device\n"); return 1; }
        printf("%s unified=%d supportsRaytracing=%d supportsRaytracingFromRender=%d\n",
               gpu.name.UTF8String, gpu.hasUnifiedMemory, gpu.supportsRaytracing, gpu.supportsRaytracingFromRender);
        if (!gpu.supportsRaytracing) return 2;

        NSString *source = @"#include <metal_stdlib>\n#include <metal_raytracing>\n"
            "using namespace metal; using namespace raytracing;\n"
            "kernel void probe(primitive_acceleration_structure scene [[buffer(0)]],\n"
            "                  device float *result [[buffer(1)]], uint i [[thread_position_in_grid]]) {\n"
            "    ray r(float3(float(i)*2, 0, 2), float3(0, 0, -1), 0.001f, 10.0f);\n"
            "    intersector<triangle_data> tracer;\n"
            "    auto hit = tracer.intersect(r, scene);\n"
            "    result[i] = hit.type == intersection_type::triangle ? hit.distance : -1.0f;\n"
            "}\n";
        NSError *error = nil;
        id<MTLLibrary> library = [gpu newLibraryWithSource:source options:nil error:&error];
        if (!library) { NSLog(@"%@", error); return 1; }
        id<MTLComputePipelineState> pipeline = [gpu newComputePipelineStateWithFunction:
            [library newFunctionWithName:@"probe"] error:&error];
        if (!pipeline) { NSLog(@"%@", error); return 1; }

        const float vertices[] = {-1,-1,0, 1,-1,0, 0,1,0};
        MTLAccelerationStructureTriangleGeometryDescriptor *triangle =
            [MTLAccelerationStructureTriangleGeometryDescriptor descriptor];
        triangle.vertexBuffer = [gpu newBufferWithBytes:vertices length:sizeof(vertices)
                                               options:MTLResourceStorageModeShared];
        triangle.vertexFormat = MTLAttributeFormatFloat3;
        triangle.vertexStride = 3 * sizeof(float);
        triangle.triangleCount = 1;
        triangle.opaque = YES;
        MTLPrimitiveAccelerationStructureDescriptor *desc = [MTLPrimitiveAccelerationStructureDescriptor descriptor];
        desc.geometryDescriptors = @[triangle];
        MTLAccelerationStructureSizes sizes = [gpu accelerationStructureSizesWithDescriptor:desc];
        id<MTLAccelerationStructure> scene = [gpu newAccelerationStructureWithSize:sizes.accelerationStructureSize];
        id<MTLBuffer> scratch = [gpu newBufferWithLength:sizes.buildScratchBufferSize options:MTLResourceStorageModePrivate];
        id<MTLBuffer> result = [gpu newBufferWithLength:2*sizeof(float) options:MTLResourceStorageModeShared];
        id<MTLCommandQueue> queue = [gpu newCommandQueue];
        id<MTLCommandBuffer> command = [queue commandBuffer];
        if (!scene || !scratch || !result || !command) return 1;
        id<MTLAccelerationStructureCommandEncoder> build = [command accelerationStructureCommandEncoder];
        [build buildAccelerationStructure:scene descriptor:desc scratchBuffer:scratch scratchBufferOffset:0];
        [build endEncoding];
        id<MTLComputeCommandEncoder> compute = [command computeCommandEncoder];
        [compute setComputePipelineState:pipeline];
        [compute setAccelerationStructure:scene atBufferIndex:0];
        [compute setBuffer:result offset:0 atIndex:1];
        [compute dispatchThreads:MTLSizeMake(2,1,1) threadsPerThreadgroup:MTLSizeMake(2,1,1)];
        [compute endEncoding];
        [command commit];
        [command waitUntilCompleted];
        if (command.status != MTLCommandBufferStatusCompleted) { NSLog(@"%@", command.error); return 1; }
        const float *hits = result.contents;
        printf("Metal triangle distances: %.3f %.3f (expected 2.000 -1.000)\n", hits[0], hits[1]);
        return fabsf(hits[0] - 2.0f) < 1e-4f && hits[1] == -1.0f ? 0 : 1;
    }
}
