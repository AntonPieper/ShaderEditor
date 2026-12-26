#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
// Turn the wheel with a finger to the side: it stays where you leave it, and
// spins on when you throw it.
#pragma se input "lib/drag/drag.frag"
uniform sampler2D drag;
#include <drag/drag.glsl>
uniform vec2 resolution;
uniform float time;

// How much of a pixel lies inside a shape that is d away.
float fill(float d) {
	return clamp(0.5 - d * min(resolution.x, resolution.y), 0.0, 1.0);
}

void main(void) {
	vec2 p = (gl_FragCoord.xy - 0.5 * resolution) / min(resolution.x, resolution.y);
	vec2 q = p - vec2(0.0, 0.06);
	float r = length(q);
	// One width of the screen turns it once around.
	float a = atan(q.y, q.x) / 6.2832 + dragged(drag).x;
	vec3 color = vec3(0.08, 0.09, 0.12);
	float spoke = abs(fract(a * 6.0) - 0.5) / 6.0 * 6.2832 * r;
	vec3 slice = 0.55 + 0.45 * cos(6.2832 * (floor(fract(a) * 6.0) / 6.0 + vec3(0.0, 0.33, 0.67)));
	color = mix(color, slice, fill(r - 0.3));
	color = mix(color, vec3(0.95), fill(max(spoke - 0.008, r - 0.3)));
	color = mix(color, vec3(0.95), fill(abs(r - 0.31) - 0.015));
	color = mix(color, vec3(0.08, 0.09, 0.12), fill(r - 0.07));
	// A finger's dot slides to and fro under it, with a trail, and arrows: drag me.
	float swing = sin(1.8 * time);
	for (int i = 5; i >= 0; --i) {
		float back = sin(1.8 * (time - 0.06 * float(i)));
		float seen = 1.0 - float(i) / 6.0;
		color = mix(color, vec3(1.0), seen * seen * fill(length(p - vec2(0.2 * back, -0.37)) - 0.04 * seen));
	}
	for (int side = -1; side <= 1; side += 2) {
		vec2 at = vec2(float(side) * (p.x - float(side) * 0.3), p.y + 0.37);
		float head = max(abs(at.y) + at.x - 0.0, -at.x - 0.045);
		color = mix(color, vec3(0.7), fill(head));
	}
	gl_FragColor = vec4(color, 1.0);
}
