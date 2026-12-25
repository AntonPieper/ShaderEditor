#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
precision highp int; // frame counts every run: in 16 bits it would wrap in two minutes
#else
precision mediump float;
#endif

/// One step of falling sand, with one pixel for each cell.
///
/// `steps=8` draws this file eight times a frame: each run goes on from what
/// the run before drew, and the first from the last run of the frame before.
/// `frame` counts the runs, not the frames, so it is the number of the step.
///
/// The picture is cut into blocks of 2 x 2 cells, and grains only change
/// places within their block. All four cells of a block look at the same
/// four cells and throw the same dice, so they agree on who goes where, and
/// **no grain is ever lost or doubled**. This is called a Margolus
/// neighbourhood.
///
/// The blocks lie elsewhere in each of four steps, so that a grain is in
/// every corner of a block once. Only then can it slide to either side:
/// with two places instead of four, sand piles up into needles.
///
/// Before the first frame the sand is the heap that `seed.frag` draws.

#pragma se pass scale=0.2 fps=60 steps=8
#pragma se output initial="seed.frag"
#pragma se input self frame=previous
uniform sampler2D grains;

#include <noise/noise.glsl>

const float FRICTION = 0.3; // how much steeper than 0 a tilt must be to move sand: its tangent
// Radius of a finger's sand, of the screen's short side.
#pragma se control "Finger size" min=0.015 max=0.12
const float POUR = 0.035;
// The share of the empty cells there that get a grain each frame.
#pragma se control "Pour speed" min=0.005 max=0.2
const float FLOW = 0.05;
const float BAND = 20.0; // seconds in which the poured sand goes through all its colours

// `grains`, declared above, is the sand one step before.
// Red: 1 where a grain is; green: its colour; blue: its shade.
uniform vec2 resolution; // size of the sand in cells
uniform int frame; // runs of this pass since the start
uniform float time; // seconds since load
uniform vec3 gravity; // m/s^2 along the phone's axes, points up; 0 without the sensor
uniform int pointerCount; // fingers on the screen now, 0..10
uniform vec3 pointers[10]; // x, y in cells of this picture, and pressure

// Downhill on the screen, as long as the sine of the tilt: 0 flat on a
// table, 1 upright. The sensor's axes are the phone's (x to its right
// edge, y to its top) and do not turn with the picture. In landscape the
// edge that points up says which way the phone was turned.
vec2 downhill() {
	if (dot(gravity, gravity) < 1.0) {
		return vec2(0.0, -1.0); // no sensor: downhill is down
	}
	vec2 up = gravity.xy / 9.81;
	if (resolution.x > resolution.y) {
		up = (up.x < 0.0 ? -1.0 : 1.0) * vec2(-up.y, up.x);
	}
	return -up;
}

// A cell; past the edge there is a wall, with red at 0.5.
vec4 cellAt(vec2 cell) {
	if (cell.x < 0.0 || cell.y < 0.0 || cell.x >= resolution.x || cell.y >= resolution.y) {
		return vec4(0.5);
	}
	return texture2D(grains, (cell + 0.5) / resolution);
}

bool grain(vec4 c) {
	return c.r > 0.75;
}

bool empty(vec4 c) {
	return c.r < 0.25;
}

// What this cell holds after step number n since the start.
vec4 fall(float n) {
	vec2 cell = floor(gl_FragCoord.xy);
	// Up and down by one cell in every step, so that nothing stops a
	// fall straight down; sideways in every second: (0, 0), (1, 1), (1, 0),
	// (0, 1).
	vec2 shift = vec2(step(0.5, mod(n, 4.0)) - step(2.5, mod(n, 4.0)), mod(n, 2.0));
	vec2 block = floor((cell + shift) / 2.0);
	vec2 dice = vec2(hash21(block + 37.0 * mod(n, 97.0)), hash21(block + 500.0 + 41.0 * mod(n, 89.0)));

	// Which of the block's sides is the lower one? Mostly the one gravity
	// points to; on a slant the next one too, as often as the slant says.
	vec2 down = downhill();
	vec2 pull = max(abs(down) - FRICTION * max(vec2(abs(down.y), abs(down.x)), 0.3), 0.0);
	float total = pull.x + pull.y;
	vec2 low = dice.x * total < pull.x ? vec2(sign(down.x), 0.0) : vec2(0.0, sign(down.y));
	vec2 side = vec2(-low.y, low.x);

	// Where in the block is this cell: 1 or -1 along low and along side.
	vec2 at = (cell + shift - 2.0 * block) * 2.0 - 1.0;
	bool isLow = dot(at, low) > 0.0;
	vec4 here = cellAt(cell);
	vec4 across = cellAt(cell - side * dot(at, side)); // beside this cell
	vec4 other = cellAt(cell - low * dot(at, low)); // above or below it
	vec4 corner = cellAt(cell - at); // at the far corner

	// Now and then a block waits, so falling sand scatters.
	if (dice.y > 3.0 * total || dice.y > 0.85) {
		return here;
	}
	bool slides = dice.y < 0.8;
	if (isLow && empty(here)) {
		if (grain(other)) {
			return other; // it falls in from above,
		}
		if (slides && empty(other) && grain(corner) && !empty(across)) {
			return corner; // or slides in, as it could not fall
		}
	}
	if (!isLow && grain(here)) {
		if (empty(other)) {
			return other;
		}
		if (slides && empty(across) && empty(corner)) {
			return corner;
		}
	}
	return here;
}

// A finger lets grains trickle into empty cells around it, once a frame: in
// its first run.
vec4 pour(vec4 here) {
	float reach = POUR * min(resolution.x, resolution.y);
	int frames = frame / 8; // a frame is eight runs
	float luck = hash21(gl_FragCoord.xy + 7.0 * mod(float(frames), 83.0));
	for (int i = 0; i < 10; ++i) {
		if (i >= pointerCount) {
			break;
		}
		if (empty(here) && luck < FLOW && distance(gl_FragCoord.xy, pointers[i].xy) < reach) {
			return vec4(1.0, mod(time, BAND) / BAND, fract(luck * 1811.0), 1.0);
		}
	}
	return here;
}

void main(void) {
	// GLSL ES 1.00 has no % for whole numbers: a - a / n * n is a mod n.
	// Going round at 40000, a whole number of frames, keeps the numbers of
	// the dice small.
	int n = frame - frame / 40000 * 40000;
	vec4 sand = fall(float(n));
	// The first run of a frame has the steps 0, 8, 16 ... for its number.
	gl_FragColor = n - n / 8 * 8 == 0 ? pour(sand) : sand;
}
