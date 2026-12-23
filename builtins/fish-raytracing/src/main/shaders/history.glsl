// A history texel stores the selected receiver's position, face/shape,
// visibility weights and sample count. Keep the tag in integer bits.
layout(set=2, binding=0) uniform sampler2D surfaces;
#ifdef TRACE_COMPUTE
#ifdef QUALITY
layout(set=2, binding=1) uniform sampler2D sky;
#endif
layout(set=2, binding=3, rgba32ui) readonly uniform uimage2D previous;
layout(set=2, binding=4, rgba32ui) writeonly uniform uimage2D result;
#else
layout(set=2, binding=1) uniform sampler2D sky;
layout(set=2, binding=2) uniform sampler2D localLight;
layout(set=2, binding=4, rgba32ui) readonly uniform uimage2D result;
#endif

vec3 surfaceAxis(uint tag) {
    uint face = tag & 7u;
    vec3 axis = vec3(0);
    axis[int((face - 1u) % 3u)] = face <= 3u ? 1.0 : -1.0;
    return axis;
}

vec2 weights(uint packedValue) {
    return vec2((packedValue >> 12) & 255u, (packedValue >> 20) & 255u) / 255.0;
}

// GI receivers are inside a 16-block radius of a [0,16) offset. Twenty
// bits at 1/8192 block precision leave twelve bits per radiance channel.
const uint bounceBit = 2048u;

vec3 radiance(uvec4 data) {
    return vec3(data.xyz >> 20) / 4095.0;
}

vec3 historyPoint(uvec4 sampleData, uint tag) {
    return (tag & bounceBit) != 0u
            ? vec3(sampleData.xyz & 0xfffffu) / 8192.0 - 64.0
            : uintBitsToFloat(sampleData.xyz);
}

bool matches(uvec4 sampleData, vec3 position, vec3 axis, uint tag) {
    if ((sampleData.w & 4095u) != tag) return false;
    vec3 diff = historyPoint(sampleData, tag) - position;
    return abs(dot(diff, axis)) < .003 && dot(diff, diff) < .25;
}
