#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

// One pixel for each sign, row 0 at the top. Red: how bright it is;
// green: which of 256 signs; blue: 1 at the head of a column. All of it
// follows from the time, nothing is remembered: that costs less than a
// second picture, and the first one is already full of signs.
#pragma se target size=64x64 fps=15

#include "../lib/noise.glsl"

uniform float time; // seconds since load

const float SPEED = 8.0; // signs a second in the fastest column
const float LENGTH = 22.0; // signs in the longest trail
const float ROUND = 125.0; // rows from one fall to the next: the dark

void main(void) {
	vec2 cell = floor(gl_FragCoord.xy);
	float t = mod(time, 3600.0);

	float light = 0.0;
	float head = 0.0;
	// Two falls in each column, at their own pace: the slower, the dimmer.
	for (int i = 0; i < 2; ++i) {
		vec2 c = vec2(cell.x, float(i));
		float pace = mix(0.35, 1.0, hash21(c + 3.0));
		// Whole falls an hour, so that nothing jumps when it wraps.
		float falls = floor(3600.0 * SPEED * pace / ROUND);
		float s = t / 3600.0 * falls + hash21(c + 8.0);
		float above = floor(fract(s) * ROUND) - cell.y;
		float trail = LENGTH * mix(0.4, 1.0, hash21(c + vec2(5.0, mod(floor(s), falls))));
		if (above >= 0.0 && above < trail) {
			float left = 1.0 - above / trail;
			light = max(light, pow(left, 1.5) * pace);
			head = max(head, above < 0.5 ? 1.0 : 0.0);
		}
	}

	// Every four seconds a sign turns into another, each at its own time.
	float turn = floor(t * 0.25 + 7.0 * hash21(cell + 0.5));
	float n = hash21(cell + 13.0 * mod(turn, 64.0));
	gl_FragColor = vec4(light, n, head, 1.0);
}
