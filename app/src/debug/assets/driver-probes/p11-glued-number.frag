#version 300 es
precision mediump float;
out vec4 c;
const int A = 2;
#define A 9
const int k = 0x1e+A;
float v32[k == 32 ? 1 : 0];
float v39[k == 39 ? 1 : 0];
void main() { c = vec4(1.0); }
#error reached
