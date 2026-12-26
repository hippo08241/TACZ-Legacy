#version 120
// 全屏四边形（NDC 坐标），由模板测试限定到瞄具镜片区域
void main() {
    gl_Position = vec4(gl_Vertex.xy, 0.0, 1.0);
}
