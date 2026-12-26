#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
// Two shapes that melt into each other, with the lines of their distance.
#include <sdf/sdf.glsl>
uniform vec2 resolution;
uniform float time;

void main(void) {
	vec2 p = (gl_FragCoord.xy - 0.5 * resolution) / min(resolution.x, resolution.y);
	float circle = sdCircle(p - vec2(0.28 * sin(time * 0.8), 0.0), 0.18);
	float box = sdRoundBox(p, vec2(0.14, 0.2), 0.05);
	float d = smoothUnion(circle, box, 0.15);
	vec3 tint = d < 0.0 ? vec3(0.95, 0.6, 0.2) : vec3(0.1, 0.13, 0.2) + 0.08 * cos(90.0 * d);
	gl_FragColor = vec4(mix(tint, vec3(1.0), 1.0 - smoothstep(0.004, 0.008, abs(d))), 1.0);
}
