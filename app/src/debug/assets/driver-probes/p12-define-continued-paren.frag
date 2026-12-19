#version 300 es
precision mediump float;
out vec4 c;
#define F\
(x) x
void main() { c = vec4(F(1.0)); }
#error reached
