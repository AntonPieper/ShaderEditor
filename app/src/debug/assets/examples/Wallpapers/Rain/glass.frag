#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

// The water on the glass. For every pixel: red and green, where on its
// drop it lies (-1..1, stored as 0..1); blue, 1 in a drop; alpha, how
// clear the glass is, 1 just wiped, 0 misted.
#pragma se pass scale=0.5 fps=30
// The picture of the frame before: only alpha is read, so that what a
// drop or a finger wiped stays clear for a while.
#pragma se input self frame=previous
uniform sampler2D before;

#include <noise/noise.glsl>

uniform vec2 resolution; // size of this pass's picture in pixels
// Seconds since load. Fall speed in Adjust makes them pass faster, for the
// cars behind the glass too.
#pragma se control "Fall speed" min=0.4 max=3.0
uniform float time;
uniform highp int frame; // how often this pass was drawn; 0 after a turn, too
uniform int pointerCount; // fingers on the screen now, 0..10
uniform vec3 pointers[10]; // x, y in pixels of this picture, and pressure

#define RUNNING 2 // layers of running drops
const float LANE = 0.23; // a running drop's lane, in screen widths
// How large the running drops are, to drag in Adjust: 1.0 is as written.
#pragma se control min=0.5 max=2.0
const float DROP_SIZE = 1.0;

// Lays a drop of radius r at c over what is there; `tail` draws out its
// upper half.
void lay(inout vec3 water, vec2 p, vec2 c, float r, float tail) {
	vec2 q = (p - c) / max(r, 1e-4);
	q.y /= q.y > 0.0 ? 1.0 + tail : 1.0;
	float inside = 1.0 - smoothstep(0.85, 1.0, length(q));
	// A tiny bead has no room for a picture: it is one colour, not grit.
	water = mix(water, vec3(q * min(r / 0.014, 1.0), 1.0), inside);
}

// Beads that hang: one in every cell, each grows for a while, is gone,
// and grows elsewhere. On wiped glass they start small again.
void beads(inout vec3 water, vec2 p, float cell, float clear) {
	vec2 id = floor(p / cell);
	float age = mod(time, 3600.0) / 3600.0 * floor(40.0 + 60.0 * hash21(id + 5.0)) + hash21(id + 9.0);
	vec2 turn = id + 37.0 * floor(age);
	float size = hash21(turn + 1.0);
	float r = cell * (0.05 + 0.26 * size * size * size) * smoothstep(0.0, 0.5, fract(age));
	r *= (1.0 - smoothstep(0.96, 1.0, fract(age))) * (1.0 - smoothstep(0.25, 0.8, clear));
	vec2 c = (id + 0.5 + 0.55 * (vec2(hash21(turn + 2.0), hash21(turn + 3.0)) - 0.5)) * cell;
	lay(water, p, c, r, 0.15);
}

void main(void) {
	float unit = min(resolution.x, resolution.y);
	vec2 p = gl_FragCoord.xy / unit;
	float height = resolution.y / unit;

	// The mist comes back by one step of 8 bits in every third draw: in
	// about 25 s. Less than a step would be rounded away.
	float clear = texture2D(before, gl_FragCoord.xy / resolution).a;
	clear = frame == 0 ? 0.0 : max(clear - step(mod(float(frame), 3.0), 0.5) / 255.0, 0.0);

	vec3 drops = vec3(0.0);
	for (int i = 0; i < RUNNING; ++i) {
		// One drop in each lane: it hangs and gathers, then runs. Whole
		// rounds an hour, so that nothing jumps when the hour wraps.
		float x = p.x + 0.5 * LANE * float(i);
		vec2 lane = vec2(floor(x / LANE), 50.0 + float(i));
		float rounds = floor(mix(130.0, 260.0, hash21(lane)));
		float s = mod(time, 3600.0) / 3600.0 * rounds + hash21(lane + 4.0);
		vec2 id = lane + vec2(0.0, 7.0 * mod(floor(s), rounds));
		float run = max(fract(s) - 0.5, 0.0) * 2.0;
		float from = height * mix(0.35, 1.05, hash21(id + 1.0));
		// Starts slowly, and in jerks: it sticks and lets go.
		float way = run * (0.35 + 0.65 * run) + 0.016 * sin(run * 30.0) * run;
		float y = from - (from + 0.15) * way;
		// The same way down for the drop and its trail: x by the height.
		float bend = hash21(id + 2.0) * 6.28;
		float mid = (lane.x + 0.5) * LANE + LANE * (0.07 * sin(5.0 * p.y + bend) + 0.02 * sin(19.0 * p.y - bend));
		float r = DROP_SIZE * mix(0.020, 0.036, hash21(id + 3.0)) * sqrt(smoothstep(0.0, 0.45, fract(s)));
		lay(drops, vec2(x, p.y), vec2(mid, y), r, 2.0 * smoothstep(0.0, 0.25, run));
		// Behind it the glass is clear, narrower than the drop; in the
		// first picture, as if it had been raining for long.
		float above = p.y - y;
		float trail = (1.0 - smoothstep(0.35 * r, 0.75 * r, abs(x - mid))) * step(0.0, above) * (1.0 - smoothstep(from - 0.15, from, p.y));
		clear = max(clear, trail * (frame == 0 ? exp(-above) : step(above, 0.12)));
	}
	for (int i = 0; i < 10; ++i) {
		if (i >= pointerCount) {
			break;
		}
		clear = max(clear, 1.0 - smoothstep(0.045, 0.065, distance(gl_FragCoord.xy, pointers[i].xy) / unit));
	}

	// Not quite round: the glass is not clean.
	vec2 q = p + 0.002 * sin(p.yx * 70.0);
	vec3 water = vec3(0.0);
	beads(water, q, 0.034, clear);
	beads(water, q + 0.4, 0.075, clear);
	water = mix(water, drops, drops.z);
	gl_FragColor = vec4(water.xy * 0.5 + 0.5, water.z, clear);
}
