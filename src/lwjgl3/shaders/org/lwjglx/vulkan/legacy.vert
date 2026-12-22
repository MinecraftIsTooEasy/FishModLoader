#version 460
layout(location = 0) in vec3 position;
layout(location = 1) in vec2 uv;
layout(location = 2) in vec4 color;
layout(location = 0) out vec4 tint;
layout(location = 1) out vec2 texCoord;
layout(push_constant) uniform State { mat4 mvp; vec4 modulation; float alpha; } state;
void main() {
    vec4 clip = state.mvp * vec4(position, 1);
    gl_Position = vec4(clip.x, -clip.y, (clip.z + clip.w) * 0.5, clip.w);
    tint = color * state.modulation;
    texCoord = uv;
}
