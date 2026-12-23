// Set 3 follows the compute inputs. The translucent draw uses four legacy sets.
#ifdef NATIVE_METAL
#ifdef WATER
layout(set=4, binding=1) uniform sampler2D waterPositions;
layout(set=4, binding=2) uniform sampler2D waterDistances;
#else
layout(set=3, binding=0) uniform sampler2D nativeDistances;
#endif
#elif defined(NATIVE_KHR)
#ifdef WATER
layout(set=4, binding=0) uniform accelerationStructureEXT scene;
#else
layout(set=3, binding=0) uniform accelerationStructureEXT scene;
#endif
#endif

// Native geometry is the conservative outer hull. Resolve the material in the
// original grid, and retrace cutouts, partial cells and ambiguous edge hits.
float surfaceHit(ivec2 pixel, vec3 origin, vec3 direction, float limit, float candidate, out ivec4 material) {
    material = ivec4(0);
#if defined(NATIVE_METAL) || defined(NATIVE_KHR)
    if (occupancy(ivec3(floor(origin))) == 0) {
#ifdef NATIVE_KHR
        rayQueryEXT query;
        rayQueryInitializeEXT(query, scene, gl_RayFlagsOpaqueEXT, 255, origin, 0.0, direction, limit);
        while (rayQueryProceedEXT(query)) {}
        float t = limit;
        if (rayQueryGetIntersectionTypeEXT(query, true) == gl_RayQueryCommittedIntersectionTriangleEXT)
            t = rayQueryGetIntersectionInstanceIdEXT(query, true) < int(grid.offset.w)
                    ? rayQueryGetIntersectionTEXT(query, true) : -1.0;
#elif defined(WATER)
        vec4 water = texelFetch(waterPositions, pixel, 0);
        // Multiple transparent layers may share a pixel. Never borrow another surface's ray.
        if (water.w == 0.0 || any(greaterThan(abs(water.xyz - origin), vec3(.0001))))
            return traceVoxel(origin, direction, limit, material);
        float t = texelFetch(waterDistances, pixel, 0).r;
#else
        float t = candidate;
#endif
        if (t < 0.0 || t >= limit) return t;
        ivec3 cell = ivec3(floor(origin + direction * (t + 0.0001)));
        int bounds;
        int slot = pageSlot(cell >> 4, bounds);
        if (slot >= 0 && occupancy(cell) == 1) {
            ivec3 p = cell & 15;
            int shape = shapeCode(slot, p.x + 16 * (p.z + 16 * p.y));
            if (shape == 0 || shape >= 64) {
                material = ivec4(cell, shape);
                return t;
            }
        }
    }
#endif
    return traceVoxel(origin, direction, limit, material);
}
