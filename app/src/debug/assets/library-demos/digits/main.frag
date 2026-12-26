#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
// Numbers as distances: the seconds since the start.
#include <digits/digits.glsl>
uniform vec2 resolution;
uniform float time;

void main(void) {
	vec2 p = (gl_FragCoord.xy - 0.5 * resolution) / min(resolution.x, resolution.y);
	float d = sdNumber(p / 0.3, mod(time, 1000.0), 1) * 0.3;
	float ink = 1.0 - smoothstep(0.012, 0.018, d);
	gl_FragColor = vec4(mix(vec3(0.08, 0.09, 0.12), vec3(0.4, 0.9, 0.7), ink), 1.0);
}
