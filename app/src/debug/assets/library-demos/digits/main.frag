#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
// Numbers and letters as shapes: how far a point is from their strokes, so
// that they can be filled, ringed and made to glow at any size.
#include <digits/digits.glsl>
uniform vec2 resolution;
uniform float time;

void main(void) {
	float side = min(resolution.x, resolution.y);
	vec2 p = (gl_FragCoord.xy - 0.5 * resolution) / side;
	float d = sdNumber((p - vec2(0.0, 0.08)) / 0.34, mod(time, 100.0), 1) * 0.34;
	vec3 color = vec3(0.08, 0.09, 0.12) + 0.1 * step(0.7, cos(160.0 * d)) * exp(-9.0 * d);
	color = mix(color, vec3(0.4, 0.95, 0.75), clamp(0.5 - (d - 0.022) * side, 0.0, 1.0));
	// 0 to 9 and A to F, the sixteen it has.
	float size = 0.085;
	float i = clamp(floor(p.x / 0.078 + 8.0), 0.0, 15.0);
	float small = sdGlyph(vec2(p.x - (i - 7.5) * 0.078, p.y + 0.34) / size, i) * size;
	color = mix(color, vec3(0.95, 0.75, 0.3), clamp(0.5 - (small - 0.006) * side, 0.0, 1.0));
	gl_FragColor = vec4(color, 1.0);
}
