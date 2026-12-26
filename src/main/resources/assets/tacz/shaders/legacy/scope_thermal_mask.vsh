#version 120
// Thermal target mask: same transform as the fixed-function entity draw.
varying vec2 texCoord;

void main() {
    gl_Position = ftransform();
    texCoord = (gl_TextureMatrix[0] * gl_MultiTexCoord0).st;
}
