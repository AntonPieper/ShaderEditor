#version 100
precision mediump float;
float k\
2 = 1.0;
#define F\
(x) x
void main() { gl_FragColor = vec4(F(k2)); }
#error reached
