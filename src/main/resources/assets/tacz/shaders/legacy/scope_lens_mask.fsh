#version 120
// 镜片遮罩：模板测试限定区域，写入 Value
uniform float Value;

void main() {
    gl_FragColor = vec4(Value);
}
