#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

// What makes the level calm: the mean of gravity over about SETTLE
// seconds, kept in three pixels, one for each axis. The sensor trembles
// by a tenth of a degree even on a table; the mean does not.
#pragma se target size=3x1
// This pass's own picture of the frame before: the mean so far.
#pragma se input "steady.frag" frame=previous
uniform sampler2D before;

#include "../lib/pack.glsl"

const float SETTLE = 0.25; // seconds; more is calmer and slower

uniform vec3 gravity; // m/s^2, about 9.81 long, points up; 0 without a sensor
uniform int frame; // frames drawn since load
uniform float timeDelta; // seconds the frame before took

void main(void) {
	float axis = floor(gl_FragCoord.x); // 0, 1 or 2
	float now = axis < 0.5 ? gravity.x : axis < 1.5 ? gravity.y : gravity.z;
	// -16..16 m/s^2 are kept as 0..1 in two channels, see pack.glsl.
	float mean = 32.0 * unpack(texture2D(before, vec2(gl_FragCoord.x / 3.0, 0.5)).rg) - 16.0;

	// A share of the way to the new value, larger after a longer frame.
	// The first frames take the value as it is.
	float share = frame < 2 ? 1.0 : 1.0 - exp(-timeDelta / SETTLE);
	gl_FragColor = vec4(pack(mix(mean, now, share) / 32.0 + 0.5), 0.0, 1.0);
}
