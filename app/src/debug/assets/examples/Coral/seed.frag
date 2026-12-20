#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

// The first seeds: a few spots in clear water.
#pragma se target scale=0.25
#include "../lib/pack.glsl"
#include "../lib/noise.glsl"

uniform vec2 resolution; // size of the reef in cells

void main(void) {
	vec2 at = gl_FragCoord.xy;
	float unit = min(resolution.x, resolution.y);
	float coral = 0.0;
	for (int i = 0; i < 14; ++i) {
		vec2 seed = vec2(hash21(vec2(float(i), 3.0)), 0.9 * hash21(vec2(7.0, float(i))));
		coral = max(coral, step(distance(at, seed * resolution), 0.02 * unit));
	}
	gl_FragColor = vec4(pack(1.0 - 0.5 * coral), pack(0.4 * coral));
}
