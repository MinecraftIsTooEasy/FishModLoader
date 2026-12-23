const float shadowRange = 24.0;
const float bias = 0.002;

float rangeWeight(float distance) {
    return 1.0 - smoothstep(shadowRange - 4.0, shadowRange, distance);
}

#ifdef DETAILED
// Use the existing lightmap as the energy budget. Missing pages and unblocked
// flames keep their share. Fade at the edge of a flame's range.
float torchShadow(vec3 origin, vec3 axis) {
    float total = 0.0, blocked = 0.0;
    for (int i = 0; i < 4; ++i) {
        vec4 flame = grid.lights[i];
        if (flame.w <= 0.0) break;
        vec3 delta = flame.xyz - origin;
        float distance = length(delta);
        float radius = min(flame.w, 12.0);
        if (distance >= radius || distance < .02) continue;
        float weight = 1.0 - distance / radius;
        total += weight;
        if (dot(axis, delta) <= 0.0) continue;
        float limit = distance - .01;
        float hit = traceVoxel(origin, delta / distance, limit);
        if (hit >= 0.0 && hit < limit) blocked += weight;
    }
    return 0.65 * blocked / max(total, 0.25);
}
#endif

#ifndef TRACE_COMPUTE
vec3 terrainLight(vec3 light, vec3 blockLight, vec3 skyLight, vec3 position) {
    vec3 normal = cross(dFdx(position), dFdy(position));
    float n = length(normal);
    if (n < 1e-10) return light;
    normal /= n;
    vec3 relative = position - grid.offset.xyz;
    if (dot(normal, relative - grid.inverseView[3].xyz) > 0.0) normal = -normal;
    ivec3 receiver = ivec3(floor(position - bias * normal));
    if (grid.sun.w < 0.0) return light * gridDebug(receiver);

    vec3 sky = max(light - blockLight, vec3(0));
    float radius = length(relative);
    if (radius >= shadowRange) return light;
    bool solar = grid.sun.w > 0.0 && dot(normal, grid.sun.xyz) > 0.0 && any(greaterThan(sky, vec3(0)));
#ifdef DETAILED
    vec3 localLight = max(light - skyLight, vec3(0));
    bool torches = grid.lights[0].w > 0.0 && any(greaterThan(localLight, vec3(0)));
#ifdef GBUFFER
    bool indirect = grid.section.w != 0 && radius < 16.0;
    if (!solar && !torches && !indirect) return light;
#else
    if (!solar && !torches) return light;
#endif
#else
    if (!solar) return light;
#endif

    // Snap the receiver plane before offsetting the ray.
    vec3 axis = round(normal);
    if (dot(axis, normal) < 0.9999 || dot(axis, axis) != 1.0) return light;
    float plane = dot(position, axis);
#ifdef DETAILED
    float correction = round(plane * 16.0) / 16.0 - plane;
#else
    float correction = round(plane) - plane;
#endif
    if (abs(correction) >= bias || occupancy(receiver) != 1) return light;
    vec3 origin = position + (correction + bias) * axis;
#ifdef GBUFFER
    int bounds;
    int slot = pageSlot(receiver >> 4, bounds);
    ivec3 cell = receiver & 15;
    int shape = shapeCode(slot, cell.x + 16 * (cell.z + 16 * cell.y));
    if (shape >= 64) shape = 0; // Palette cubes have full geometry. Keep history flags in bits 9 and 10.
    int face = int(dot(abs(axis), vec3(1, 2, 3))) + (dot(axis, vec3(1)) < 0.0 ? 3 : 0);
    int tag = face | (shape << 3) | (solar ? 512 : 0) | (torches ? 1024 : 0);
    if (indirect) tag |= 2048;
    surface = vec4(origin, float(tag));
    skyEnergy.rgb = sky;
    localEnergy.rgb = localLight;
    return light;
#else
    vec3 loss = vec3(0);
    if (solar) {
        float hit = traceVoxel(origin, grid.sun.xyz, shadowRange);
        if (hit >= 0.0 && hit < shadowRange) loss = min(grid.sun.w, 0.6) * rangeWeight(hit) * sky;
    }
#ifdef DETAILED
    if (torches) loss += torchShadow(origin, axis) * localLight;
#endif
    return light - rangeWeight(radius) * min(loss, light);
#endif
}
#endif
