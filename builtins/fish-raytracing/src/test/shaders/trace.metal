#include <metal_stdlib>
#include <metal_raytracing>
using namespace metal;
using namespace raytracing;

kernel void trace(instance_acceleration_structure scene [[buffer(0)]],
                  constant uint2 &params [[buffer(1)]],
                  texture2d<float, access::read> origins [[texture(0)]],
                  texture2d<float, access::write> distances [[texture(1)]],
                  uint2 p [[thread_position_in_grid]]) {
    if (p.x >= origins.get_width() || p.y >= origins.get_height()) return;
    float4 origin = origins.read(p);
    float3 direction = params.x == 2 ? float3(origin.w, 1, 0) : float3(origin.w, 0, -1);
    ray r(origin.xyz, normalize(direction), 0.001f, 24.0f);
    intersector<triangle_data, instancing> tracer;
    auto hit = tracer.intersect(r, scene);
    float t = params.x == 0 ? -1.0f : 24.0f;
    if (hit.type == intersection_type::triangle) t = hit.instance_id < params.y ? hit.distance : -1.0f;
    distances.write(float4(t), p);
}
