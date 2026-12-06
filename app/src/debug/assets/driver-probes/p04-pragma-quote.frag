#version 300 es
precision mediump float;
out vec4 c;
#pragma parameter X "a /* b" 1.0
void main() { c = vec4(1.0); }
#error reached
