#version 300 es
precision mediump float;
out vec4 c;
#include "a/*b.glsl"
void main() { c = vec4(1.0); }
#error reached
