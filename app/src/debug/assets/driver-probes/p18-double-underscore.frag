#version 300 es
precision mediump float;
out vec4 c;
#define __FAST__ 1
#ifdef __FAST__
#error fast
#endif
void main() { c = vec4(1.0); }
#error reached
