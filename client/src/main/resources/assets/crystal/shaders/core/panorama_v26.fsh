#version 330
#extension GL_ARB_separate_shader_objects : require

// Minecraft 26.1+ form of panorama.fsh (M10, D-68): same effect, 26.1 shader conventions
#include <minecraft:dynamictransforms.glsl>

uniform samplerCube Sampler0;

layout(location = 0) in vec3 texCoord0;
layout(location = 1) in vec2 crystalClip;

layout(location = 0) out vec4 fragColor;

// ColorModulator.x = saturation (1 = vanilla), .y = blur radius in radians, .z = moved up (panorama.vsh),
// .w = one page of the crystal-mode switch (D-73): 10 + line keeps what's above the line, -10 + line what's below it
// (the line in screen space, -1 bottom to 1 top); vanilla's 1 keeps everything
const int TAPS = 16;
const float GOLDEN_ANGLE = 2.39996323;

void main() {
    float page = ColorModulator.w;
    if (abs(page) > 5.0) {
        float y = crystalClip.x / crystalClip.y;
        if (page > 0.0 ? y < page - 10.0 : y >= page + 10.0) {
            discard;
        }
    }
    vec3 dir = normalize(texCoord0);
    float radius = ColorModulator.y;
    vec4 color;
    if (radius <= 0.0) {
        color = texture(Sampler0, dir);
    } else {
        // Vogel disk on the plane tangent to the view direction: even coverage, no banding
        vec3 up = abs(dir.y) < 0.99 ? vec3(0.0, 1.0, 0.0) : vec3(1.0, 0.0, 0.0);
        vec3 tangent = normalize(cross(up, dir));
        vec3 bitangent = cross(dir, tangent);
        color = vec4(0.0);
        for (int i = 0; i < TAPS; i++) {
            float fi = float(i) + 0.5;
            float r = sqrt(fi / float(TAPS)) * radius;
            float a = fi * GOLDEN_ANGLE;
            color += texture(Sampler0, dir + (cos(a) * tangent + sin(a) * bitangent) * r);
        }
        color /= float(TAPS);
    }
    float luma = dot(color.rgb, vec3(0.2126, 0.7152, 0.0722));
    color.rgb = mix(vec3(luma), color.rgb, ColorModulator.x);
    fragColor = color;
}
