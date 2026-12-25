#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

/// The water the ink drifts in: how fast it moves, and where to.
///
/// A flow this soft needs few pixels, so it is worked out here for one in
/// 256 of the screen's, and `ink.frag` reads it between them. That leaves
/// time for three sizes of swirls, one within the other.

#pragma se pass scale=0.0625 fps=30

#include <noise/noise.glsl>

uniform vec2 resolution; // size of this pass's picture in pixels
uniform float time; // seconds since load, faster with Speed in Adjust
uniform vec3 gravity; // m/s^2 along the phone's axes; 0 without the sensor

// How many swirls lie side by side.
#pragma se control min=1.0 max=5.0
const float SWIRLS = 2.0;

// Water cannot pile up: what flows into a place flows out again. A flow
// along the height lines of any hills is like that, and never climbs.
// These are the hills, and they change slowly.
float hills(vec2 p) {
	return valueNoise(p + 0.03 * time)
		+ 0.40 * valueNoise(2.3 * p + vec2(9.0, 0.07 * time))
		+ 0.14 * valueNoise(5.1 * p - vec2(0.13 * time, 4.0));
}

void main(void) {
	vec2 p = SWIRLS * gl_FragCoord.xy / min(resolution.x, resolution.y);
	// At right angles to the slope: that is along the height line.
	const float E = 0.05;
	float dx = hills(p + vec2(E, 0.0)) - hills(p - vec2(E, 0.0));
	float dy = hills(p + vec2(0.0, E)) - hills(p - vec2(0.0, E));
	vec2 v = 0.4 * vec2(dy, -dx) / (2.0 * E);

	// Downhill is against gravity, along the phone's axes; in landscape
	// the screen's axes are the phone's turned.
	vec2 down = -gravity.xy / 9.81;
	if (resolution.x > resolution.y) {
		down = (gravity.x < 0.0 ? -1.0 : 1.0) * vec2(-down.y, down.x);
	}
	v += 0.12 * down;
	// -1..1 does not fit into a picture, 0..1 does.
	gl_FragColor = vec4(0.5 + 0.5 * clamp(v, -1.0, 1.0), 0.0, 1.0);
}
