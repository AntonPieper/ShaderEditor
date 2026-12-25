#version 300 es
precision highp float;

/// The garden as one finds it: straight grooves, and rings around the
/// stones, as on water.

#include "garden.glsl"

uniform vec2 resolution; // size of this pass in pixels
out vec4 slope; // which way the sand rises, 0.5 is level

void main() {
	vec2 edge = 0.5 * resolution / min(resolution.x, resolution.y);
	vec2 p = (2.0 * gl_FragCoord.xy / resolution - 1.0) * edge;

	// Straight: the grooves run from left to right.
	vec2 across = vec2(0.0, 1.0);
	float u = p.y;
	// The nearest stone, if one is nearer than four grooves.
	float near = 4.0 * GROOVE;
	for (int i = 0; i < 4; ++i) {
		vec2 q = onStone(p, edge, i);
		float away = (length(q) - 1.0) * STONES[i].z * STONES[i].w;
		if (away < near) {
			near = away;
			u = away;
			across = normalize(p - STONES[i].xy * edge + 1e-6);
		}
	}
	slope = vec4(0.5 + 0.5 * groove(u) * across, 0.0, 1.0);
}
