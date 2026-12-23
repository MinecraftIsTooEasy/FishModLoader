#version 460
layout(location = 0) in vec3 position;
layout(location = 1) in vec2 uv;
layout(location = 2) in vec4 color;
layout(location = 3) in vec4 packedNormal;
layout(location = 4) in ivec2 brightness;
layout(location = 5) in float oppositeZ;
layout(location = 0) out vec4 tint;
layout(location = 1) out vec3 texCoord;
layout(location = 2) out vec2 lightCoord;
layout(location = 3) out vec4 fog;
layout(location = 4) out float distanceToEye;
layout(location = 5) flat out vec4 fogParams;
layout(location = 6) flat out vec4 flatTint;
layout(location = 7) flat out float flatShading;

#ifdef VOXEL_GRID
// VOXEL_SOURCE
layout(location = 8) out vec3 gridPosition;
#endif

struct State {
    mat4 model;
    mat4 textureMatrix;
    vec4 lightTransform;
    vec4 coords;
    vec4 fogColor;
    vec4 fogSettings;
    vec4 normal;
    vec4 ambient;
    vec4 direction0;
    vec4 diffuse0;
    vec4 direction1;
    vec4 diffuse1;
    vec4 flags;
#ifdef TERRAIN_BATCH
    mat4 mvp;
#endif
};
layout(set = 2, binding = 0, std430) readonly buffer World { State draws[]; };
layout(push_constant) uniform Draw { mat4 mvp; vec4 modulation; float alpha; uint index; vec2 pixel; } draw;

void main() {
#ifdef TERRAIN_BATCH
    State s = draws[draw.index + uint(gl_InstanceIndex)];
    mat4 transform = s.mvp;
#else
    State s = draws[draw.index];
    mat4 transform = draw.mvp;
#endif
    vec4 vertex = vec4(position, 1);
#ifdef VOXEL_GRID
    gridPosition = (grid.inverseView * (s.model * vertex)).xyz + grid.offset.xyz;
#endif
    vec4 clip = transform * vertex;
    bool outline = draw.pixel.x > 0;
    if (outline) {
        vec4 other = transform * vec4(uv, oppositeZ, 1);
        vec2 delta = (other.xy * clip.w - clip.xy * other.w) / draw.pixel;
        vec2 perpendicular = vec2(-delta.y, delta.x) / max(length(delta), 1e-7);
        clip.xy += perpendicular * draw.pixel * clip.w * ((gl_VertexIndex & 1) == 0 ? -1 : 1);
    }
    gl_Position = vec4(clip.x, -clip.y, (clip.z + clip.w) * 0.5, clip.w);
    vec4 st = s.textureMatrix * (s.coords.w > 0 ? vertex : vec4(uv, 0, 1));
    texCoord = outline ? vec3(0, 0, 1) : st.xyw;
    lightCoord = (s.coords.z > 0 ? vec2(brightness) : s.coords.xy) * s.lightTransform.xy + s.lightTransform.zw;
    tint = clamp(color * draw.modulation, 0, 1);
    if (s.ambient.w > 0) {
        vec3 n = s.normal.w > 0 ? packedNormal.xyz : s.normal.xyz;
        n = normalize(transpose(inverse(mat3(s.model))) * n);
        vec3 diffuse = s.diffuse0.rgb * s.diffuse0.a * max(0, dot(n, s.direction0.xyz))
                     + s.diffuse1.rgb * s.diffuse1.a * max(0, dot(n, s.direction1.xyz));
        vec3 ka = s.flags.x != 0 ? tint.rgb : vec3(0.2);
        vec3 kd = s.flags.x == 5634 ? tint.rgb : vec3(0.8);
        tint.rgb = clamp(ka * s.ambient.rgb + kd * diffuse, 0, 1);
    }
    flatTint = tint;
    flatShading = s.flags.y;
    fog = s.fogColor;
    fogParams = s.fogSettings;
    distanceToEye = abs((s.model * vertex).z);
}
