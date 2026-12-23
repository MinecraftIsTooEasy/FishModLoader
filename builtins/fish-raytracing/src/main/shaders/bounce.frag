#version 460
// HISTORY_SOURCE
layout(location=0) out vec4 gain;

void main() {
    ivec2 p = ivec2(gl_FragCoord.xy);
    vec4 s = texelFetch(surfaces, p, 0);
    uint tag = uint(s.w);
    if ((tag & bounceBit) == 0u) discard;
    vec3 axis = surfaceAxis(tag);
    vec3 incoming = vec3(0);
    float total = 0.0;
    // Filter irradiance, then reapply the full-resolution receiver texture.
    for (int y = -1; y <= 1; y++) {
        for (int x = -1; x <= 1; x++) {
            ivec2 q = p / 2 + ivec2(x, y);
            if (any(lessThan(q, ivec2(0))) || any(greaterThanEqual(q, imageSize(result)))) continue;
            uvec4 data = imageLoad(result, q);
            if (!matches(data, s.xyz, axis, tag)) continue;
            vec2 offset = vec2(q * 2 - p) + .5;
            float weight = 1.0 / (1.0 + .25 * dot(offset, offset));
            incoming += weight * radiance(data);
            total += weight;
        }
    }
    if (total <= 0.0) discard;
    uint rgb = uint(round(texelFetch(sky, p, 0).a * 255.0)) |
              (uint(round(texelFetch(localLight, p, 0).a * 255.0)) << 8);
    vec3 diffuse = vec3(rgb & 31u, (rgb >> 5) & 63u, rgb >> 11) / vec3(31, 63, 31);
    gain = vec4(diffuse * (incoming / total), 0);
}
