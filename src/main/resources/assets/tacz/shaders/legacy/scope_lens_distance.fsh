#version 120
// 移植自上游 TACZ 1.2.0 scope_lens_distance.fsh（jump flood 的一步）
uniform sampler2D Sampler0;
uniform vec2 MapSize;
uniform vec2 PixelScale;
uniform float JumpStep;
uniform float TextureSize;

void main() {
    vec2 pixel = floor(gl_FragCoord.xy);
    vec4 best = vec4(0.0);
    float bestDistance = 1e30;
    for (int y = -1; y <= 1; y++) {
        for (int x = -1; x <= 1; x++) {
            vec2 neighbour = pixel + vec2(float(x), float(y)) * JumpStep;
            if (any(lessThan(neighbour, vec2(0.0))) || any(greaterThanEqual(neighbour, MapSize))) continue;
            vec4 encoded = texture2D(Sampler0, (neighbour + 0.5) / TextureSize);
            vec4 bytes = floor(encoded * 255.0 + 0.5);
            vec2 seed = vec2(bytes.r * 256.0 + bytes.g, bytes.b * 256.0 + bytes.a) - 1.0;
            if (seed.x < 0.0) continue;
            vec2 delta = (seed - pixel) * PixelScale;
            float distanceSquared = dot(delta, delta);
            if (distanceSquared < bestDistance) {
                bestDistance = distanceSquared;
                best = encoded;
            }
        }
    }
    gl_FragColor = best;
}
