#ifdef QUALITY
vec3 waveNormal(vec3 position, float phase, float distance) {
    // Integer spatial frequencies close exactly over 256 world blocks. Reduce
    // section coordinates before converting to float, including negative worlds.
    vec2 p = (position.xz + vec2(grid.section.xz & 15) * 16.0) / 256.0;
    vec3 cycles = vec3(dot(p, vec2(43, 65)), dot(p, vec2(-83, 36)), dot(p, vec2(141, -92)));
    vec3 waves = cos(6.283185307 * (cycles + phase * vec3(9, -13, 17)));
    vec2 slope = vec2(.55, .83) * (.012 * waves.x)
               + vec2(-.92, .40) * (.008 * waves.y)
               + vec2(.84, -.55) * (.005 * waves.z);
    slope *= 1.0 - smoothstep(12.0, shadowRange, distance);
    return normalize(vec3(slope.x, 1, slope.y));
}
#endif

bool waterRay(vec3 position, vec2 uv, out vec3 origin, out vec3 direction, out float distance) {
    vec3 normal = cross(dFdx(position), dFdy(position));
    vec3 eyeRay = position - grid.offset.xyz - grid.inverseView[3].xyz;
    distance = length(eyeRay);
    if (distance >= shadowRange || eyeRay.y >= -bias || abs(normal.y) < 1e-10
            || abs(normal.y) < .9999 * length(normal)) return false;
    // Glass, ice, flowing sprites and stale geometry must pass through unchanged.
    vec4 water = grid.palette[0];
    if (any(lessThanEqual(water.zw, water.xy)) || any(lessThan(uv, water.xy))
            || any(greaterThan(uv, water.zw))) return false;
    ivec3 block = ivec3(floor(position - vec3(0, bias, 0)));
    int bounds;
    int slot = pageSlot(block >> 4, bounds);
    if (slot < 0) return false;
    ivec3 cell = block & 15;
    if (shapeCode(slot, cell.x + 16 * (cell.z + 16 * cell.y)) != 5) return false;

    vec3 up = vec3(0, 1, 0);
#ifdef QUALITY
    float phase = grid.palette[15].w;
    if (phase >= 0.0) {
        // Fade the perturbation at grazing angles to keep the ray above the plane.
        float amplitude = smoothstep(.01, .08, -eyeRay.y / distance);
        up = normalize(mix(up, waveNormal(position, phase, distance), amplitude));
    }
#endif
    direction = reflect(eyeRay / distance, up);
    origin = position + vec3(0, bias, 0);
    return true;
}

#ifndef WATER_POSITION
vec3 reflectWater(vec3 base, vec3 light, vec3 position, vec2 uv) {
    vec3 origin, direction;
    float distance;
    if (!waterRay(position, uv, origin, direction, distance)) return base;
    ivec4 material;
    float t = surfaceHit(ivec2(gl_FragCoord.xy), origin, direction, shadowRange, 0.0, material);
    if (t < 0.0) return base;
    vec3 sky = grid.palette[15].rgb * smoothstep(.03, .94, lightCoord.y);
    vec3 radiance = sky;
    if (t < shadowRange) {
        vec3 albedo = voxelAlbedo(material, origin + direction * t, direction);
        radiance = mix(sky, albedo * light * .8, rangeWeight(t));
    }
    // Schlick-style grazing weight adjusted for the original translucent blend.
    float weight = .10 + .80 * pow(clamp(1.0 - direction.y, 0.0, 1.0), 5.0);
    return mix(base, radiance, weight * rangeWeight(distance));
}
#endif
