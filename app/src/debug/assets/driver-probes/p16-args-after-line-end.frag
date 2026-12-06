#version 300 es
precision mediump float;
out vec4 c;
float f(float x) { return x; }
#define f(x) macroPath
#define g f
void main() { c = vec4(g
(2.0)); }
#error reached
