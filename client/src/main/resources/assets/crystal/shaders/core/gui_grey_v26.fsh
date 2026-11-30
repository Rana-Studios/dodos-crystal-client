#version 330
#extension GL_ARB_separate_shader_objects : require

// 26.1+ form of gui_grey.fsh (M10): explicit locations, the new DynamicTransforms order

// Other mods' full-screen menu backgrounds in crystal mode (D-46): faded to
// grey like the title panorama, following the crystal-mode switch. The amount
// arrives in the vertex colour's red channel (0 = full colour, 1 = grey); the
// picture itself is drawn white-tinted, so nothing else needs the colour.

layout(std140) uniform DynamicTransforms {
    mat4 ModelViewMat;
    mat4 TextureMat;
    vec4 ColorModulator;
    vec3 ModelOffset;
};

uniform sampler2D Sampler0;

layout(location = 0) in vec2 texCoord0;
layout(location = 1) in vec4 vertexColor;

layout(location = 0) out vec4 fragColor;

void main() {
    vec4 color = texture(Sampler0, texCoord0);
    if (color.a == 0.0) {
        discard;
    }
    float luma = dot(color.rgb, vec3(0.2126, 0.7152, 0.0722));
    color.rgb = mix(color.rgb, vec3(luma), vertexColor.r);
    fragColor = vec4(color.rgb, color.a * vertexColor.a) * ColorModulator;
}
