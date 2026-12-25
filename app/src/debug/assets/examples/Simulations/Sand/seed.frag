#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

/// The first sand: dunes in layers of colour.
///
/// As large as the pass that lets it fall, so that one pixel here is one
/// grain there.

#pragma se pass scale=0.2
#include <noise/noise.glsl>

uniform vec2 resolution; // size of the sand in cells

void main(void) {
	vec2 p = gl_FragCoord.xy / min(resolution.x, resolution.y);
	float tall = resolution.y / min(resolution.x, resolution.y);
	float dune = tall * (0.2 + 0.14 * sin(3.4 * p.x + 0.4)) + 0.05 * sin(9.0 * p.x);
	float layer = p.y / tall * 2.6 + 0.16 * sin(5.0 * p.x + 1.0) + 0.1 * valueNoise(4.0 * p);
	gl_FragColor = vec4(step(p.y, dune), clamp(layer, 0.0, 0.99), hash21(gl_FragCoord.xy), 1.0);
}
