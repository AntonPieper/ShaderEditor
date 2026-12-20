#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

// The first water, drawn at the start and when the screen turns: two
// rings on their way, so that the first picture is not a still one.
#include "height.glsl"

uniform vec2 resolution; // size of this pass's picture in pixels

#pragma se target scale=0.083333

float ring(float d, float r) {
	float x = (d - r) / 2.2;
	return 0.16 * cos(1.4 * x) * exp(-x * x * 0.5);
}

void main(void) {
	float a = distance(gl_FragCoord.xy, resolution * vec2(0.62, 0.64));
	float b = distance(gl_FragCoord.xy, resolution * vec2(0.22, 0.36));
	// A step ago they were smaller: so they travel outwards.
	float now = ring(a, 22.0) + ring(a, 12.0) + 0.6 * ring(b, 9.0);
	float old = ring(a, 21.35) + ring(a, 11.35) + 0.6 * ring(b, 8.35);
	gl_FragColor = vec4(pack(now), pack(old));
}
