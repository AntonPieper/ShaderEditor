precision mediump float;

#include "lib/shapes.glsl"

uniform float time;
uniform vec2 resolution;

float edge = 0.01;

float wave(float x) {
	return sin(x * 6.0);
}

vec2 wave(vec2 x) {
	return sin(x * 6.0);
}

float tri(float x);

float tri(float x) {
	return abs(fract(x) - 0.5);
}

float pulse(float t) {
	float k = 3.0;
	return SCALED(t);
}

void main() {
	vec2 uv = gl_FragCoord.xy / resolution;
	Circle c = Circle(vec2(0.5), RADIUS);
	float d = disc(uv, c);
#ifdef GL_OES_standard_derivatives
	float edge = 0.02;
#endif
	float shade = smoothstep(edge, -edge, d);
#if 0
	shade = hidden(shade);
#endif
	float w = wave(uv.x) + tri(time) + ring(0.1) + pulse(0.1);
	gl_FragColor = vec4(vec3(shade) * w, 1.0) + missingValue;
}
