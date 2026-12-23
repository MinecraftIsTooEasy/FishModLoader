// Cosine-weighted hemisphere. A per-tile rotation decorrelates neighbors,
// while a low-discrepancy sequence covers both dimensions over time.
vec3 bounceDirection(vec3 axis, uint seed, int frame) {
    seed = (seed ^ (seed >> 16)) * 0x7feb352du;
    seed = (seed ^ (seed >> 15)) * 0x846ca68bu;
    vec2 shift = vec2(seed & 65535u, seed >> 16) / 65536.0;
    vec2 sampleUV = fract(shift + float(frame) * vec2(.754877666, .569840296));
    float angle = 6.283185307 * sampleUV.x;
    vec3 tangent = axis.yzx;
    vec3 bitangent = cross(axis, tangent);
    return sqrt(1.0 - sampleUV.y) * axis +
            sqrt(sampleUV.y) * (cos(angle) * tangent + sin(angle) * bitangent);
}

// Evaluate direct lighting at the secondary hit. Never reuse the receiver's
// visibility or bounce off the already composited image.
vec3 bounceLight(vec3 origin, vec3 normal) {
    vec3 light = vec3(0);
    float solar = grid.sun.w * dot(normal, grid.sun.xyz);
    if (solar > 0.0 && traceVoxel(origin, grid.sun.xyz, shadowRange) >= shadowRange)
        light = vec3(solar);

    // Bound cost to one additional local visibility ray. Rank by distance
    // falloff and incidence, excluding lights behind the reflecting face.
    float best = 0.0;
    vec3 direction = vec3(0);
    float limit = 0.0;
    for (int i = 0; i < 4; ++i) {
        vec4 flame = grid.lights[i];
        if (flame.w <= 0.0) break;
        vec3 delta = flame.xyz - origin;
        float d = length(delta);
        float radius = min(flame.w, 12.0);
        if (d >= radius || d < .02) continue;
        float attenuation = 1.0 - d / radius;
        float weight = dot(normal, delta / d) * attenuation * attenuation;
        if (weight > best) {
            best = weight;
            direction = delta / d;
            limit = d - .01;
        }
    }
    if (best > 0.0 && traceVoxel(origin, direction, limit) >= limit)
        light += best * vec3(1, .72, .42);
    return min(light, vec3(1));
}

vec3 diffuseBounce(ivec2 tile, ivec2 selected, vec3 origin, vec3 axis, uint seed, int frame) {
    float candidate = 0.0;
#ifdef NATIVE_METAL
    // Reuse the exact direction traced by Metal, including for the shape fallback.
    vec3 delta = texelFetch(nativeDistances, tile, 0).yzw;
    candidate = length(delta);
    if (candidate == 0.0) return vec3(0);
    vec3 direction = delta / candidate;
#else
    vec3 direction = bounceDirection(axis, seed, frame);
#endif
    ivec4 material;
#ifdef QUALITY
    // Reuse an upward diffuse sample to estimate the visible sky. Require both
    // skylight in the original lightmap and a known, unobstructed path.
    bool testSky = grid.sun.w > 0.0 && direction.y > 0.0
            && any(greaterThan(texelFetch(sky, selected, 0).rgb, vec3(0)));
    float t = traceVoxel(origin, direction, testSky ? shadowRange : 6.0, material);
    if (testSky && t >= shadowRange) {
        float fade = 1.0 - smoothstep(12.0, 16.0, length(origin - grid.offset.xyz));
        return .16 * grid.sun.w * grid.palette[15].rgb * fade * (.5 + .5 * direction.y);
    }
#else
    float t = surfaceHit(tile, origin, direction, 6.0, candidate, material);
#endif
    // Partial shapes and cutouts occlude, but have no reliable cube-face normal.
    if (t <= 0.0 || t >= 6.0 || (material.w > 0 && material.w < 64)) return vec3(0);
    vec3 hit = origin + t * direction;
    vec3 p = hit - vec3(material.xyz) - .5;
    vec3 edge = abs(p);
    vec3 normal = edge.x >= max(edge.y, edge.z) ? vec3(sign(p.x), 0, 0)
                : edge.y >= edge.z ? vec3(0, sign(p.y), 0) : vec3(0, 0, sign(p.z));
    if (dot(direction, normal) >= 0.0) return vec3(0);
    vec3 light = bounceLight(hit + normal * bias, normal);
    if (all(equal(light, vec3(0)))) return vec3(0);
    vec3 albedo = voxelAlbedo(material, hit, direction);
    float fade = (1.0 - smoothstep(3.0, 6.0, t))
               * (1.0 - smoothstep(12.0, 16.0, length(origin - grid.offset.xyz)));
    return .75 * fade * light * albedo;
}
