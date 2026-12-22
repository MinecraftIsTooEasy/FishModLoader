#version 460
layout(location = 0) out vec3 color;

const vec2 positions[3] = vec2[](vec2(0, -0.8), vec2(-0.8, 0.7), vec2(0.8, 0.7));
const vec3 colors[3] = vec3[](vec3(1, 0.22, 0.08), vec3(0.06, 1, 0.55), vec3(0.04, 0.28, 1));

void main() {
    gl_Position = vec4(positions[gl_VertexIndex], 0, 1);
    color = colors[gl_VertexIndex];
}
