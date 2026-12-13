#version 450
layout(location=0, xfb_buffer=0, xfb_offset=0, xfb_stride=4) out uint captured;
void main() {
    captured = uint(gl_VertexIndex * gl_VertexIndex + 7);
    float x = float((gl_VertexIndex << 1) & 2);
    float y = float(gl_VertexIndex & 2);
    gl_Position = vec4(x * 2.0 - 1.0, y * 2.0 - 1.0, 0.0, 1.0);
}
