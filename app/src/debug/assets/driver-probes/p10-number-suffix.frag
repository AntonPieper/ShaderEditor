#version 300 es
precision mediump float;
out vec4 c;
#define oo
float x = 1.0foo;
void main() { c = vec4(x); }
#error reached
