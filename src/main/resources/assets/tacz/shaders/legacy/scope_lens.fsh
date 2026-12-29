#version 120
// 移植自上游 TACZ 1.2.0 scope_lens.fsh（GLSL 150 → 120）。
// 没有镜片轮廓距离场时 ContourReady 为 0，退回椭圆近似；本帧没有热成像目标遮罩时 ThermalReady 为 0。
uniform sampler2D Sampler0;
uniform sampler2D Sampler1;
uniform sampler2D Sampler2;
uniform vec2 ScreenSize;
uniform vec2 LensCenter;
uniform vec2 LensRadius;
uniform int ContourReady;
uniform vec4 ContourRect;
uniform vec2 ContourSize;
uniform float ContourTextureSize;
uniform float Distortion;
uniform float Aberration;
uniform float EdgeWidth;
uniform float VignetteStrength;
uniform float VignetteWidth;
uniform vec3 LensTint;
uniform int VisionMode;
uniform int ThermalReady;
uniform float VisionGain;
uniform float VisionNoise;
uniform float SensorTime;

vec2 clampUv(vec2 uv) {
    vec2 halfTexel = 0.5 / ScreenSize;
    return clamp(uv, halfTexel, 1.0 - halfTexel);
}

float luminance(vec3 color) {
    return dot(color, vec3(0.2126, 0.7152, 0.0722));
}

float grain() {
    vec2 pixel = floor(gl_FragCoord.xy);
    float frame = floor(SensorTime * 30.0);
    return fract(sin(dot(pixel, vec2(12.9898, 78.233)) + frame * 37.719) * 43758.5453) - 0.5;
}

vec3 ironbow(float heat) {
    vec3 cold = vec3(0.015, 0.01, 0.06);
    vec3 purple = vec3(0.30, 0.025, 0.48);
    vec3 red = vec3(0.90, 0.10, 0.035);
    vec3 yellow = vec3(1.0, 0.82, 0.12);
    if (heat < 0.35) return mix(cold, purple, heat / 0.35);
    if (heat < 0.65) return mix(purple, red, (heat - 0.35) / 0.30);
    if (heat < 0.85) return mix(red, yellow, (heat - 0.65) / 0.20);
    return mix(yellow, vec3(1.0), (heat - 0.85) / 0.15);
}

float distanceToEdge(vec2 uv) {
    if (ContourReady == 0) {
        return 1.0 - clamp(length((uv - LensCenter) / max(LensRadius, vec2(0.00001))), 0.0, 1.0);
    }
    vec2 cellSize = ContourRect.zw / ContourSize;
    vec2 cell = clamp(floor((gl_FragCoord.xy - ContourRect.xy) / cellSize), vec2(0.0), ContourSize - 1.0);
    vec4 bytes = floor(texture2D(Sampler2, (cell + 0.5) / ContourTextureSize) * 255.0 + 0.5);
    vec2 seed = vec2(bytes.r * 256.0 + bytes.g, bytes.b * 256.0 + bytes.a) - 1.0;
    // 画面内没有镜片外的像素（例如镜片充满屏幕）：没有可见的边缘
    if (seed.x < 0.0) return 1e6;
    vec2 exterior = ContourRect.xy + (seed + 0.5) * cellSize;
    float pixels = max(length(gl_FragCoord.xy - exterior) - 0.5 * min(cellSize.x, cellSize.y), 0.0);
    // 相对镜片短边的一半，过渡宽度随镜片大小而不是分辨率变化
    return pixels / max(min(LensRadius.x * ScreenSize.x, LensRadius.y * ScreenSize.y), 1.0);
}

void main() {
    vec2 uv = gl_FragCoord.xy / ScreenSize;
    vec2 relative = uv - LensCenter;

    float ramp = 0.0;
    float edge = 0.0;
    if (EdgeWidth > 0.0 || (VignetteStrength > 0.0 && VignetteWidth > 0.0)) {
        float dist = distanceToEdge(uv);
        if (EdgeWidth > 0.0) {
            float width = 0.155 * EdgeWidth;
            ramp = 1.0 - smoothstep(0.0, min(width * 3.0, 1.0), dist);
        }
        if (VignetteStrength > 0.0 && VignetteWidth > 0.0) {
            float falloff = dist / (0.155 * VignetteWidth);
            edge = exp(-falloff * falloff) * VignetteStrength;
        }
    }

    vec2 sampleUv = uv - relative * Distortion * ramp;
    bool digital = VisionMode == 1 || VisionMode == 2 || (VisionMode >= 3 && ThermalReady != 0);
    vec2 split = digital ? vec2(0.0) : relative * Aberration * ramp;
    vec3 scene = vec3(
        texture2D(Sampler0, clampUv(sampleUv - split)).r,
        texture2D(Sampler0, clampUv(sampleUv)).g,
        texture2D(Sampler0, clampUv(sampleUv + split)).b
    );
    vec3 color = scene * LensTint;
    if (VisionMode == 1 || VisionMode == 2) {
        float signal = 1.0 - exp(-pow(max(luminance(scene), 0.0), 0.65) * VisionGain);
        signal = clamp(signal + grain() * VisionNoise, 0.0, 1.0);
        vec3 phosphor = VisionMode == 1 ? vec3(0.18, 1.0, 0.28) : vec3(0.82, 0.94, 1.0);
        color = phosphor * signal;
    } else if (VisionMode >= 3 && ThermalReady != 0) {
        float detail = clamp(luminance(scene), 0.0, 1.0);
        float target = texture2D(Sampler1, clampUv(sampleUv)).r;
        float heat = mix(0.06 + detail * 0.24, 0.78 + detail * 0.20, target);
        heat = clamp(heat + grain() * VisionNoise, 0.0, 1.0);
        if (VisionMode == 3) color = vec3(heat);
        else if (VisionMode == 4) color = vec3(1.0 - heat);
        else color = ironbow(heat);
    }
    gl_FragColor = vec4(color * (1.0 - edge), 1.0);
}
