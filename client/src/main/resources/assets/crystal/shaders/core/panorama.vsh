#version 330

#moj_import <minecraft:dynamictransforms.glsl>
#moj_import <minecraft:projection.glsl>

// Vanilla's panorama vertex shader, plus one thing: ColorModulator.z moves the whole picture up the screen
// (in screen heights x 2) and .w cuts it at a line, so the crystal-mode switch can push one panorama page out and the next one in (D-73)
in vec3 Position;
out vec3 texCoord0;
out vec2 crystalClip;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    gl_Position.y += ColorModulator.z * gl_Position.w;
    crystalClip = gl_Position.yw;

    texCoord0 = Position;
}
