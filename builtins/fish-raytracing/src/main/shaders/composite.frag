#version 460
// HISTORY_SOURCE
layout(location=0) out vec4 loss;

void main() {
    ivec2 p = ivec2(gl_FragCoord.xy);
    vec4 s = texelFetch(surfaces, p, 0);
    if (s.w == 0.0) discard;
    uint tag = uint(s.w);
    vec3 axis = surfaceAxis(tag);
    ivec2 base = p / 2;
#ifndef QUALITY
    ivec2 stepDir = (p & 1) * 2 - 1;
#endif
    vec2 visibility = vec2(0);
    float total = 0.0;
#ifdef QUALITY
    for (int i = 0; i < 9; ++i) {
        ivec2 q = base + ivec2(i % 3, i / 3) - 1;
#else
    for (int i = 0; i < 4; ++i) {
        ivec2 q = base + stepDir * ivec2(i & 1, i >> 1);
#endif
        if (any(lessThan(q, ivec2(0))) || any(greaterThanEqual(q, imageSize(result)))) continue;
        uvec4 data = imageLoad(result, q);
        if (!matches(data, s.xyz, axis, tag)) continue;
#ifdef QUALITY
        vec3 delta = historyPoint(data, tag) - s.xyz;
        vec2 offset = vec2(q * 2 - p) + .5;
        float weight = 1.0 / (1.0 + .45 * dot(offset, offset) + 64.0 * dot(delta, delta));
#else
        float weight = i == 0 ? 9.0 : i == 3 ? 1.0 : 3.0;
#endif
        visibility += weights(data.w) * weight;
        total += weight;
    }
    if (total == 0.0) discard;
    visibility /= total;
    // Reverse subtract from the original world color. Never touch alpha or depth.
    loss = vec4(visibility.x * texelFetch(sky, p, 0).rgb +
                visibility.y * texelFetch(localLight, p, 0).rgb, 0);
}
