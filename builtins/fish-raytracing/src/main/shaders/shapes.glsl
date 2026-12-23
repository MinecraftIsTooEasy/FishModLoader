// See VoxelShape for the byte layout. Water is tagged even though its occupancy bit is clear.
int shapeCode(int slot, int bit) {
    uint word = grid.pages[slot].shapes[bit >> 2];
    return int((word >> ((bit & 3) * 8)) & 255u);
}

// Clip to both the current cell and the finite light segment. Parallel rays on
// a boundary stay in the box. Touching a corner at one instant is not a hit.
float boxHit(vec3 p, vec3 d, float start, float end, vec3 lo, vec3 hi) {
    bvec3 parallel = lessThan(abs(d), vec3(1e-7));
    if (any(bvec3(parallel.x && (p.x < lo.x || p.x > hi.x),
                  parallel.y && (p.y < lo.y || p.y > hi.y),
                  parallel.z && (p.z < lo.z || p.z > hi.z)))) return end;
    vec3 inv = 1.0 / mix(d, vec3(1), parallel);
    vec3 a = (lo - p) * inv, b = (hi - p) * inv;
    vec3 nearT = mix(min(a, b), vec3(start), parallel);
    vec3 farT = mix(max(a, b), vec3(end), parallel);
    float enter = max(start, max(nearT.x, max(nearT.y, nearT.z)));
    float leave = min(end, min(farT.x, min(farT.y, farT.z)));
    return enter < leave ? enter : end;
}

vec2 faceUV(vec3 point, vec3 direction) {
    vec3 face = clamp(point, 0.0, 1.0);
    vec3 edge = abs(face - .5);
    return edge.y >= max(edge.x, edge.z) ? face.xz
            : vec2(edge.x > edge.z ? (direction.x < 0.0 ? 1.0 - face.z : face.z)
                                   : (direction.z > 0.0 ? 1.0 - face.x : face.x), 1.0 - face.y);
}

float hitShape(int code, vec3 p, vec3 d, float start, float end) {
    if (code == 0 || code >= 64) return start;
    if (code <= 4) {
        vec4 rect = grid.leaves[code - 1];
        if (any(lessThanEqual(rect.zw, rect.xy))) return end;
        vec2 uv = faceUV(p + d * start, d);
        return textureLod(baseTexture, mix(rect.xy, rect.zw, uv), 0.0).a > 0.1 ? start : end;
    }
    int mask = code & 15;
    if (code >= 32) {
        float y = code >= 48 ? 0.5 : 0.0;
        float hit = boxHit(p, d, start, end, vec3(0, y, 0), vec3(1, y + 0.5, 1));
        for (int i = 0; i < 4 && mask != 0; i++) {
            if ((mask & (1 << i)) == 0) continue;
            vec3 lo = vec3(0.5 * float(i & 1), 0.5 - y, 0.5 * float(i >> 1));
            hit = boxHit(p, d, start, hit, lo, lo + 0.5);
        }
        return hit;
    }
    if (code < 16) return end;
    float hit = boxHit(p, d, start, end, vec3(.375, 0, .375), vec3(.625, 1, .625));
    if (mask == 0) mask = 3; // R196 renders an isolated fence with X rails.
    for (int i = 1; i <= 2; ++i) {
        float y = float(i) * .375;
        if ((mask & 3) != 0)
            hit = boxHit(p, d, start, hit, vec3((mask & 1) != 0 ? 0.0 : .5, y, .4375),
                         vec3((mask & 2) != 0 ? 1.0 : .5, y + .1875, .5625));
        if ((mask & 12) != 0)
            hit = boxHit(p, d, start, hit, vec3(.4375, y, (mask & 4) != 0 ? 0.0 : .5),
                         vec3(.5625, y + .1875, (mask & 8) != 0 ? 1.0 : .5));
    }
    return hit;
}
