#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
// Clouds from fbm, four octaves of smooth noise.
#include <noise/noise.glsl>
uniform vec2 resolution;
uniform float time;

void main(void) {
	vec2 p = 4.0 * gl_FragCoord.xy / min(resolution.x, resolution.y);
	float clouds = fbm(p + vec2(0.15 * time, fbm(p + 0.1 * time)));
	gl_FragColor = vec4(mix(vec3(0.15, 0.3, 0.55), vec3(0.95), smoothstep(0.35, 0.8, clouds)), 1.0);
}
