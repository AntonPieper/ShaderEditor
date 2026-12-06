#version 300 es
precision mediump float;
out vec4 c;
#if 0
x = "a/*b";
#endif
void main() { c = vec4(1.0); }
#error reached
