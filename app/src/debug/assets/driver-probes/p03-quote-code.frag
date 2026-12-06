#version 300 es
precision mediump float;
out vec4 c;
/* x = "a/*b"; would sit here */
float u = 1.0; // "a/*b"
void main() { c = vec4(1.0); }
#define T u "a/*b" u
#error reached
