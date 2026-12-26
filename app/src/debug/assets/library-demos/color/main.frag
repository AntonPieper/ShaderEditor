#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
// Palettes: one line of numbers each.
#include <color/color.glsl>
uniform vec2 resolution;
uniform float time;

void main(void) {
	vec2 uv = gl_FragCoord.xy / resolution;
	float t = uv.x + 0.08 * time;
	float row = floor(uv.y * 3.0);
	vec3 shift = row < 1.0 ? vec3(0.0, 0.33, 0.67) : row < 2.0 ? vec3(0.0, 0.1, 0.2) : vec3(0.3, 0.2, 0.2);
	vec3 tint = palette(t, vec3(0.5), vec3(0.5), vec3(1.0), shift);
	gl_FragColor = vec4(tint * step(0.03, fract(uv.y * 3.0)), 1.0);
}
