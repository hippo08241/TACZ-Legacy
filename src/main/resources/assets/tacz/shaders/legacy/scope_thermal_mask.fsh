#version 120
// Port of upstream TACZ 1.2.0 scope_thermal_mask.fsh: cutout silhouettes in flat white.
uniform sampler2D Sampler0;
varying vec2 texCoord;

void main() {
    if (texture2D(Sampler0, texCoord).a < 0.1) discard;
    gl_FragColor = vec4(1.0);
}
