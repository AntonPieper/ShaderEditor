// What the user has set, and where the fingers are: read from
// controls.frag. Whoever includes this declares `controls` first.
const int DRAWS = 0, ERASES = 1, INSPECTS = 2; // tools
const int NORMAL = 0, SEES_HEAT = 1, SEES_PRESSURE = 2; // views
const int ONE_STEP = 1, EMPTY = 2, BEGIN = 3; // commands, for a single frame
const int FINGERS = 4; // as many can draw at once

struct Controls {
	int material, tab, tool;
	float size; // radius of the brush in units
	bool paused;
	int view, speed; // speed: 0 slow, 1 half, 2 full
	bool tilts;
	bool menu;
	int held; // the part of the screen that is held, NOTHING for none
	int command;
	int fingers; // how many draw in the room
};

ivec4 stateAt(int i) {
	return ivec4(texelFetch(controls, ivec2(i, 0), 0) * 255.0 + 0.5);
}

Controls readControls() {
	ivec4 a = stateAt(0), b = stateAt(1), c = stateAt(2);
	return Controls(a.x, a.y, a.z, float(a.w), b.x > 0, b.y, b.z, b.w > 0, c.x > 0, c.y, c.z, c.w);
}

// Where a finger is now, and where it was a frame before: 0..1.
vec4 strokeOf(int finger) {
	ivec4 now = stateAt(4 + finger), last = stateAt(4 + FINGERS + finger);
	return vec4(now.xz * 256 + now.yw, last.xz * 256 + last.yw) / 65535.0;
}
