#version 300 es
precision mediump float;
out vec4 c;
#define CAT(a, b) a##b
float CAT(fo, o) = 1.0;
void main() { c = vec4(foo); }
#error reached
