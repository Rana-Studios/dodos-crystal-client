#version 330
#extension GL_ARB_separate_shader_objects : require

// 26.1+ form of gui_dark.fsh (M10): explicit locations, the new DynamicTransforms order

// Dark GUIs (DESIGN §Crystal Options, Aesthetic): vanilla's light grey GUI
// textures redrawn in CC's dark palette. Only grey pixels change; anything
// coloured (furnace flames, arrows, item icons in textures) keeps its colour.
// With HOT defined (hovered widgets), the white edge turns accent purple.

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

vec3 dark(float l) {
    // Vanilla GUI greys -> CC panel colours (Style.java)
    const float K[6] = float[6](0.0, 0.216, 0.333, 0.545, 0.776, 1.0);
    const vec3 C[6] = vec3[6](
        vec3(0.102, 0.102, 0.129),
        vec3(0.043, 0.043, 0.059),
        vec3(0.055, 0.055, 0.071),
        vec3(0.078, 0.078, 0.098),
        vec3(0.110, 0.110, 0.141),
        vec3(0.184, 0.184, 0.231));
    for (int i = 0; i < 5; i++) {
        if (l <= K[i + 1]) {
            return mix(C[i], C[i + 1], (l - K[i]) / (K[i + 1] - K[i]));
        }
    }
    return C[5];
}

void main() {
    vec4 tex = texture(Sampler0, texCoord0);
    if (tex.a == 0.0) {
        discard;
    }
    float mx = max(tex.r, max(tex.g, tex.b));
    float mn = min(tex.r, min(tex.g, tex.b));
    vec3 rgb = tex.rgb;
    if (mx - mn < 0.07) {
        float l = (tex.r + tex.g + tex.b) / 3.0;
        rgb = dark(l);
#ifdef HOT
        if (l > 0.92) {
            rgb = vec3(0.608, 0.361, 1.0);
        }
#endif
    }
    vec4 color = vec4(rgb, tex.a) * vertexColor;
    fragColor = color * ColorModulator;
}
