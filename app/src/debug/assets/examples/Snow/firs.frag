#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

// Two rows of firs in the channels of one picture. Red: a near tree;
// green: how easily snow lies there. Blue: both for the trees further
// off, 0 for none, from 0.5 in a tree to 1 where snow lies.
// Drawn once, and kept by forest.frag.

#include "../lib/noise.glsl"

uniform vec2 resolution; // size of this pass's picture in pixels

#define TIERS 18

// Adds a fir with its foot at `foot`: x, 1 in the tree; y, 1 on the
// upper side of a branch, where snow comes first, down to 0 below.
void fir(inout vec2 tree, vec2 p, vec2 foot, float height, float seed) {
	vec2 q = (p - foot) / height;
	if (abs(q.x) > 0.3 || q.y < -0.1 || q.y > 1.05) {
		return;
	}
	float px = 1.5 / height / min(resolution.x, resolution.y);
	float side = q.x < 0.0 ? 1.0 : 2.0;
	float x = abs(q.x);
	// Needles and twigs fray all lower rims.
	float fray = 0.022 * valueNoise(q * vec2(90.0, 30.0) + seed) + 0.012 * valueNoise(q * vec2(260.0, 60.0));
	// The stem, down into the drift.
	float stem = 0.004 + 0.012 * (1.0 - q.y);
	tree = mix(tree, vec2(1.0, 0.0), smoothstep(-px, px, stem - x) * step(q.y, 0.99));
	// Skirts of branches from the lowest to the top, each over the last.
	for (int i = 0; i < TIERS; ++i) {
		float k = float(i) / float(TIERS); // 0 at the foot .. 1 at the top
		float h = hash21(vec2(float(i) + 20.0 * side, seed));
		float wide = 0.235 * pow(1.0 - k, 0.9) * (0.75 + 0.4 * h) + 0.008;
		float from = 0.16 + 0.84 * (1.0 - pow(1.0 - k, 1.35));
		float s = x / wide;
		if (q.y > from || s > 1.04) {
			continue;
		}
		// The branches slope down and rise again a little at the tip.
		float upper = from - wide * (1.05 * s - 0.28 * s * s * s) - 0.006 * valueNoise(q * 70.0 + h);
		float lower = from - wide * 0.77 - 0.035 * (1.0 - k) * (1.0 - s) - fray * (1.0 - 0.6 * k) * max(1.0 - s * s * s, 0.1);
		float body = smoothstep(-px, px, upper - q.y) * smoothstep(-px, px, q.y - lower);
		float below = (upper - q.y) / (0.014 + 0.034 * (1.0 - k));
		float lies = clamp(1.0 - below * (0.5 + 1.1 * valueNoise(q * vec2(60.0, 25.0) + 9.0 * h)), 0.0, 1.0);
		tree = mix(tree, vec2(1.0, lies), body);
	}
}

void main(void) {
	float unit = min(resolution.x, resolution.y);
	vec2 p = gl_FragCoord.xy / unit;
	vec2 size = resolution / unit;

	vec2 far = vec2(0.0);
	for (int i = 0; i < 9; ++i) {
		float k = float(i);
		float h = hash21(vec2(k, 3.0));
		fir(far, p, vec2((k + 0.2 + 0.6 * h) / 9.0 * size.x, 0.10 * size.y), size.y * mix(0.17, 0.36, hash21(vec2(k, 6.0))), k);
	}
	// Three near ones: a tall one cut by the left edge, two on the right.
	vec2 near = vec2(0.0);
	fir(near, p, vec2(0.90 * size.x, 0.03 * size.y), 0.46 * size.y, 21.0);
	fir(near, p, vec2(0.66 * size.x, 0.01 * size.y), 0.24 * size.y, 22.0);
	fir(near, p, vec2(0.08 * size.x, 0.0), 0.68 * size.y, 23.0);
	gl_FragColor = vec4(near, 0.5 * far.x * (1.0 + far.y), 1.0);
}
