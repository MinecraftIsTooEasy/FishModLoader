#include <metal_stdlib>
#include <metal_raytracing>
using namespace metal;
using namespace raytracing;

struct Params {
    uint sequence, solids;
    float x, y, z, eyeX, eyeY, eyeZ;
};

static float distanceToHit(instance_acceleration_structure scene, uint solids,
                           float3 origin, float3 direction, float limit) {
    ray r(origin, direction, 0.0f, limit);
    intersector<triangle_data, instancing> tracer;
    auto hit = tracer.intersect(r, scene);
    if (hit.type != intersection_type::triangle) return limit;
    return hit.instance_id < solids ? hit.distance : -1.0f;
}

#ifdef GI
// Same stratified hemisphere as indirect.glsl. Return the sampled vector to
// Vulkan so a different transcendental implementation cannot move the hit.
static float3 bounceDirection(uint tag, uint seed, uint frame) {
    uint face = tag & 7u;
    float3 axis = 0;
    axis[(face - 1u) % 3u] = face <= 3u ? 1.0f : -1.0f;
    seed = (seed ^ (seed >> 16)) * 0x7feb352du;
    seed = (seed ^ (seed >> 15)) * 0x846ca68bu;
    float2 shift = float2(seed & 65535u, seed >> 16) / 65536.0f;
    float2 uv = fract(shift + float(frame) * float2(.754877666f, .569840296f));
    float angle = 6.283185307f * uv.x;
    float3 tangent = axis.yzx;
    return sqrt(1.0f - uv.y) * axis +
            sqrt(uv.y) * (cos(angle) * tangent + sin(angle) * cross(axis, tangent));
}
#endif

kernel void trace(instance_acceleration_structure scene [[buffer(0)]],
                  constant Params &params [[buffer(1)]],
                  texture2d<float, access::read> surfaces [[texture(0)]],
                  texture2d<float, access::write> distances [[texture(1)]],
#ifdef WATER
                  texture2d<float, access::read> water [[texture(2)]],
                  texture2d<float, access::write> reflections [[texture(3)]],
#endif
                  uint2 tile [[thread_position_in_grid]]) {
    if (tile.x >= distances.get_width() || tile.y >= distances.get_height()) return;
    uint seed = tile.x * 73856093u ^ tile.y * 19349663u;
    seed ^= seed >> 13;
    float4 s = 0;
    for (uint i = 0; i < 4; i++) {
        uint index = (seed + params.sequence + i) & 3u;
        uint2 p = tile * 2 + uint2(index & 1, index >> 1);
        if (p.x >= surfaces.get_width() || p.y >= surfaces.get_height()) continue;
        if (s.w == 0) s = surfaces.read(p);
#ifdef WATER
        // Water uses every pixel, independent of the rotating opaque sample.
        if ((params.sequence & 512u) != 0) {
            float4 o = water.read(p);
            if (o.w != 0) {
                float3 eye = float3(params.eyeX, params.eyeY, params.eyeZ);
                float3 incident = o.xyz - float3(0, .002f, 0) - eye;
                float3 direction = normalize(incident * float3(1, -1, 1));
                float t = distanceToHit(scene, params.solids, o.xyz, direction, 24.0f);
                reflections.write(float4(t), p);
            }
        }
#else
        if (s.w != 0) break;
#endif
    }
    uint tag = uint(s.w);
    float4 result = float4(24, 0, 0, 0);
    if ((tag & 512u) != 0)
        result.x = distanceToHit(scene, params.solids, s.xyz, float3(params.x, params.y, params.z), 24.0f);
#ifdef GI
    if ((tag & 2048u) != 0) {
        float3 d = bounceDirection(tag, seed, params.sequence & 255u);
        float t = distanceToHit(scene, params.solids, s.xyz, d, 6.0f);
        // Miss and unknown produce no bounce. Keep direction for inside-cell fallback.
        result.yzw = d * (t <= 0 || t >= 6 ? 7.0f : t);
    }
#endif
    distances.write(result, tile);
}
