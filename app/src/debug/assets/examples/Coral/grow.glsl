// One step of two stuffs that react while they spread (Gray and Scott,
// 1984). Food is everywhere; coral eats it, doubles, and slowly dies.
// Food spreads twice as fast, so only what sticks out finds fresh food:
// that is why it grows into branches.

#include "../lib/pack.glsl"

const float FEED = 0.0545; // food that comes in each step
const float DEATH = 0.0615; // coral that dies each step, besides
const float SAND = 0.0200; // how much more of it dies off the rocks

// The pass that includes this declares `rocks`, the ground, and `reef`,
// the coral one step before: food in red and green, coral in blue and
// alpha.
uniform vec2 resolution; // size of the reef in cells

vec2 reefAt(vec2 cell) {
	return unpackTwo(texture2D(reef, cell / resolution));
}

vec2 grow() {
	vec2 at = gl_FragCoord.xy;
	vec2 here = reefAt(at);
	vec2 spread = 0.2 * (reefAt(at + vec2(-1.0, 0.0)) + reefAt(at + vec2(1.0, 0.0)) +
			reefAt(at + vec2(0.0, -1.0)) + reefAt(at + vec2(0.0, 1.0))) +
		0.05 * (reefAt(at + vec2(-1.0, -1.0)) + reefAt(at + vec2(-1.0, 1.0)) +
			reefAt(at + vec2(1.0, -1.0)) + reefAt(at + vec2(1.0, 1.0))) - here;
	vec4 ground = texture2D(rocks, at / resolution);
	float death = DEATH + SAND * (1.0 - ground.b);
	// What spreads less makes finer branches; each rock has its own. At a
	// lower quality a cell is larger, so it spreads over fewer of them.
	float unit = min(resolution.x, resolution.y);
	float size = max(ground.a * min(unit * unit / (270.0 * 270.0), 1.0), 0.4);
	float eaten = here.x * here.y * here.y;
	return here + size * vec2(1.0, 0.5) * spread +
		vec2(FEED * (1.0 - here.x) - eaten, eaten - (FEED + death) * here.y);
}
