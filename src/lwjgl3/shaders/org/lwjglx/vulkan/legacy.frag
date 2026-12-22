#version 460
layout(location = 0) in vec4 tint;
layout(location = 1) in vec3 texCoord;
layout(location = 2) in vec2 lightCoord;
layout(location = 3) in vec4 fog;
layout(location = 4) in float distanceToEye;
layout(location = 5) flat in vec4 fogParams;
layout(location = 6) flat in vec4 flatTint;
layout(location = 7) flat in float flatShading;
layout(location = 0) out vec4 fragment;
layout(set = 0, binding = 0) uniform sampler2D baseTexture;
layout(set = 1, binding = 0) uniform sampler2D lightmap;
layout(push_constant) uniform Draw { mat4 mvp; vec4 modulation; float alpha; uint index; vec2 pixel; } draw;
void main() {
    fragment = (flatShading > 0 ? flatTint : tint) * textureProj(baseTexture, texCoord) * texture(lightmap, lightCoord);
    if (fragment.a <= draw.alpha) discard;
    if (fogParams.w != 0) {
        float d = distanceToEye * fogParams.z;
        float visibility = fogParams.w == 9729 ? (fogParams.y - distanceToEye) / max(fogParams.y - fogParams.x, 0.0001)
                         : exp(fogParams.w == 2049 ? -d*d : -d);
        fragment.rgb = mix(fog.rgb, fragment.rgb, clamp(visibility, 0, 1));
    }
}
