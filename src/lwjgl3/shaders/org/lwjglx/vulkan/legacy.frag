#version 460
layout(location = 0) in vec4 tint;
layout(location = 1) in vec2 texCoord;
layout(location = 0) out vec4 fragment;
layout(push_constant) uniform State { mat4 mvp; vec4 modulation; float alpha; } state;
void main() {
    fragment = tint;
    if (fragment.a <= state.alpha) discard;
}
