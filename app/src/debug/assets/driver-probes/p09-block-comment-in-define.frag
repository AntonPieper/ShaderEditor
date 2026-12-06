#version 300 es
precision mediump float;
out vec4 c;
#define A /* c
*/ 1.0
void main() { c = vec4(A); }
#error reached
