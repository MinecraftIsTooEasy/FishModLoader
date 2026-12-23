// std430 layout shared with TerrainLightingData. Coordinates are relative to the camera section.
struct VoxelPage {
    ivec4 label;
    uint words[128];
#ifdef DETAILED
    uint shapes[1024];
#endif
};
#ifdef TRACE_COMPUTE
#define GRID_SET 1
#else
#define GRID_SET 3
#endif
layout(set = GRID_SET, binding = 0, std430) readonly buffer TerrainGrid {
    mat4 inverseView;
    ivec4 section;
    vec4 offset; // eye offset within section, then number of solid instances before unknown boxes
    vec4 sun;
#ifdef DETAILED
    vec4 leaves[4];
    vec4 lights[4];
#endif
    VoxelPage pages[512];
#if defined(WATER) || defined(GI)
    vec4 palette[16];
#endif
} grid;

#ifdef VOXEL_FRAGMENT
int pageSlot(ivec3 delta, out int bounds) {
    if (any(lessThan(delta, ivec3(-4))) || any(greaterThan(delta, ivec3(3)))) return -1;
    ivec3 section = grid.section.xyz + delta;
    ivec3 p = section & 7;
    int slot = p.x + 8 * (p.z + 8 * p.y);
    ivec4 label = grid.pages[slot].label;
    bounds = label.w;
    if (bounds == 0 || any(notEqual(label.xyz, section))) return -1;
    return slot;
}

int occupancy(ivec3 block) {
    int bounds;
    int slot = pageSlot(block >> 4, bounds);
    if (slot < 0) return -1;
    ivec3 local = block & 15;
    int bit = local.x + 16 * (local.z + 16 * local.y);
    return int((grid.pages[slot].words[bit >> 5] >> (bit & 31)) & 1u);
}

vec3 gridDebug(ivec3 block) {
    int state = occupancy(block);
    if (state < 0) return vec3(1);
    if (state == 0) return vec3(1, 0.42, 0.16);
    // Alternate cyan and green on unit boundaries, with blue stripes at section starts.
    if (any(equal(block & 15, ivec3(0)))) return vec3(0.28, 0.5, 1);
    return ((block.x ^ block.y ^ block.z) & 1) == 0 ? vec3(0.15, 1, 1) : vec3(0.25, 1, 0.32);
}
#endif
