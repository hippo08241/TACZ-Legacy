#version 120
// 移植自上游 TACZ 1.2.0 scope_lens_seed.fsh（GLSL 150 → 120，texelFetch 改为按像素中心采样）
uniform sampler2D Sampler0;
uniform vec2 SourceSize;
uniform vec2 MapSize;
uniform vec4 MaskRect;

void main() {
    vec2 pixel = floor(gl_FragCoord.xy);
    vec2 source = floor(clamp(MaskRect.xy + (pixel + 0.5) / MapSize * MaskRect.zw, vec2(0.0), SourceSize - 1.0));
    float mask = texture2D(Sampler0, (source + 0.5) / SourceSize).r;
    // 镜片之外的像素是距离变换的种子；0 表示镜片内还没有种子的像素
    vec2 coordinate = pixel + 1.0;
    vec2 high = floor(coordinate / 256.0);
    vec2 low = mod(coordinate, 256.0);
    gl_FragColor = mask < 0.5 ? vec4(high.x, low.x, high.y, low.y) / 255.0 : vec4(0.0);
}
