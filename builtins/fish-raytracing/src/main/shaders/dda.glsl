// Traverse at section scale first. Within one section, test occupied cells:
// its label and bounds have already been checked by the outer DDA.
float traceSection(int slot, ivec3 section, vec3 origin, vec3 direction, ivec3 stride,
                   vec3 delta, float start, float end, out ivec4 material) {
    material = ivec4(0);
    vec3 local = origin - vec3(section * 16);
    vec3 entry = local + direction * start;
    ivec3 cell = ivec3(floor(entry));
    // A ray starting on a plane belongs to the cell it enters.
    cell -= ivec3(lessThan(stride, ivec3(0))) * ivec3(equal(entry, vec3(cell)));
    cell = clamp(cell, ivec3(0), ivec3(15));
    vec3 edge = vec3(cell + max(stride, ivec3(0)));
    vec3 next = mix(abs(edge - local) * delta, vec3(1e20), equal(stride, ivec3(0)));
    float t = start;
    // A line can cross at most 15 interior planes per axis.
    for (int i = 0; i < 46; ++i) {
        int bit = cell.x + 16 * (cell.z + 16 * cell.y);
        if (((grid.pages[slot].words[bit >> 5] >> (bit & 31)) & 1u) != 0u) {
#ifdef DETAILED
            float stop = min(end, min(next.x, min(next.y, next.z)));
            int code = shapeCode(slot, bit);
            float hit = hitShape(code, local - vec3(cell), direction, t, stop);
            if (hit < stop) {
                material = ivec4(section * 16 + cell, code);
                return hit;
            }
#else
            return t;
#endif
        }
        t = min(next.x, min(next.y, next.z));
        if (t >= end) break;
        bvec3 crossed = lessThanEqual(next, vec3(t + 1e-6));
        cell += mix(ivec3(0), stride, crossed);
        if (any(greaterThan(uvec3(cell), uvec3(15)))) break;
        next += mix(vec3(0), delta, crossed);
    }
    return end;
}

// Unit direction. -1 is unknown, limit is clear, [0,limit) is the first hit.
float traceVoxel(vec3 origin, vec3 direction, float limit, out ivec4 material) {
    material = ivec4(0);
    ivec3 section = ivec3(floor(origin / 16.0));
    ivec3 stride = ivec3(sign(direction));
    vec3 delta = 1.0 / max(abs(direction), vec3(1e-7));
    vec3 edge = vec3((section + max(stride, ivec3(0))) * 16);
    vec3 next = mix(abs(edge - origin) * delta, vec3(1e20), equal(stride, ivec3(0)));
    int bandShift = 4 * ((int(floor(origin.z)) & 15) >> 1);
    float t = 0.0;
    // A 24-block ray crosses at most two section boundaries per axis.
    for (int i = 0; i < 7; ++i) {
        float end = min(limit, min(next.x, min(next.y, next.z)));
        if (end > t) {
            int bounds;
            int slot = pageSlot(section, bounds);
            if (slot < 0) return -1.0;
            // The R196 sun stays in one two-block Z band and always travels upward.
            int top = (bounds >> bandShift) & 15;
            if (top == 15) top = 16;
            if (direction.y < 0.0 || direction.z != 0.0 || (top > 0 && origin.y + direction.y * t < float(section.y * 16 + top) + 0.0001)) {
                float hit = traceSection(slot, section, origin, direction, stride, delta, t, end, material);
                if (hit < end) return hit;
            }
        }
        if (end >= limit) return limit;
        // Advance tied axes together so touching a corner never enters a side cell.
        bvec3 crossed = lessThanEqual(next, vec3(end + 1e-6));
        section += mix(ivec3(0), stride, crossed);
        next += mix(vec3(0), 16.0 * delta, crossed);
        t = end;
    }
    return -1.0;
}

float traceVoxel(vec3 origin, vec3 direction, float limit) {
    ivec4 unused;
    return traceVoxel(origin, direction, limit, unused);
}
