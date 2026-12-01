#version 330
#extension GL_ARB_separate_shader_objects : require

// Minecraft 26.1+ form of panorama.vsh (M10, D-68): ColorModulator.z moves the picture up the screen (D-73)
#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>

layout(location = 0) in vec3 Position;
layout(location = 0) out vec3 texCoord0;
layout(location = 1) out vec2 crystalClip;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    gl_Position.y += ColorModulator.z * gl_Position.w;
    crystalClip = gl_Position.yw;

    texCoord0 = Position;
}
