#version 300 es
precision mediump float;
out vec4 c;
#pragma foo /*
#error raw
// */
void main() { c = vec4(1.0); }
#error reached
