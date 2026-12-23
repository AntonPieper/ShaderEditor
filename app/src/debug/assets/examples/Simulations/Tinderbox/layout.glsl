// Where everything on the screen is. The drawing and the finger ask the
// same question here, so what is seen is what is touched.
//
// Lengths are in units, 400 to the short side of the screen, which makes
// one about a dp of a phone. y points up. Upright the toolbox lies below
// the room, in landscape to the right of it.
#ifndef LAYOUT_GLSL
#define LAYOUT_GLSL

const float SHORT = 400.0;
const float BELOW = 206.0; // height of the toolbox upright
const float BESIDE = 268.0; // width of the toolbox in landscape

// The parts one can touch; those with a + come in several, one after
// the other.
const int NOTHING = 0, ROOM = 1, ERASE = 2, INSPECT = 3, SIZE = 4, STEP = 5, PAUSE = 6, MENU = 7, SHEET = 8, WIPE = 9, AGAIN = 10;
const int TAB = 20; // + 0..5
const int SLOT = 30; // + 0..5
const int VIEWS = 40; // + 0..2
const int SPEEDS = 50; // + 0..2
const int PULLS = 60; // + 0..1

struct Spot {
	int part;
	vec2 at; // from the middle of the part
	vec2 size;
};

vec2 screenIn(vec2 pixels) {
	return pixels * SHORT / min(pixels.x, pixels.y);
}

// The room in units: its lower left and its upper right corner.
vec4 roomIn(vec2 screen) {
	return screen.y >= screen.x
		? vec4(0.0, BELOW, screen)
		: vec4(0.0, 0.0, screen.x - BESIDE, screen.y);
}

// The room in whole cells of a picture that covers the screen.
ivec4 roomOf(ivec2 cells) {
	vec2 screen = screenIn(vec2(cells));
	return ivec4(ceil(roomIn(screen) * vec2(cells).xyxy / screen.xyxy - 0.01));
}

bool within(ivec2 cell, ivec4 room) {
	return all(greaterThanEqual(cell, room.xy)) && all(lessThan(cell, room.zw));
}

// Is p in a block of columns x rows equal parts, counted from the upper
// left? `corner` is the block's upper left one.
bool block(vec2 p, vec2 corner, vec2 size, ivec2 count, int first, inout Spot spot) {
	vec2 q = vec2(p.x - corner.x, corner.y - p.y) / size;
	ivec2 i = ivec2(floor(q));
	if (any(lessThan(i, ivec2(0))) || any(greaterThanEqual(i, count))) {
		return false;
	}
	vec2 f = (fract(q) - 0.5) * size;
	spot = Spot(first + i.y * count.x + i.x, vec2(f.x, -f.y), size);
	return true;
}

// The lower left corner of the menu's sheet.
vec2 sheetIn(vec2 screen) {
	return screen.y >= screen.x ? vec2(12.0, BELOW + 8.0) : vec2(screen.x - BESIDE - 384.0, 20.0);
}

const vec2 SHEET_SIZE = vec2(376.0, 236.0);

Spot spotAt(vec2 p, vec2 screen, bool menu) {
	Spot spot = Spot(ROOM, vec2(0.0), vec2(0.0));
	if (menu) {
		vec2 q = p - sheetIn(screen);
		if (all(greaterThan(q, vec2(0.0))) && all(lessThan(q, SHEET_SIZE))) {
			spot = Spot(SHEET, q, SHEET_SIZE);
			block(q, vec2(88.0, 226.0), vec2(92.0, 52.0), ivec2(3, 1), VIEWS, spot)
				|| block(q, vec2(88.0, 172.0), vec2(92.0, 52.0), ivec2(3, 1), SPEEDS, spot)
				|| block(q, vec2(88.0, 118.0), vec2(138.0, 52.0), ivec2(2, 1), PULLS, spot)
				|| block(q, vec2(12.0, 60.0), vec2(176.0, 50.0), ivec2(2, 1), WIPE, spot);
			return spot;
		}
	}
	bool upright = screen.y >= screen.x;
	if (upright ? p.y >= BELOW : p.x < screen.x - BESIDE) {
		return spot;
	}
	spot = Spot(NOTHING, vec2(0.0), vec2(0.0));
	if (upright) {
		block(p, vec2(8.0, 202.0), vec2(64.0, 44.0), ivec2(6, 1), TAB, spot)
			|| block(p, vec2(8.0, 156.0), vec2(64.0, 76.0), ivec2(6, 1), SLOT, spot)
			|| block(p, vec2(8.0, 74.0), vec2(50.0, 50.0), ivec2(2, 1), ERASE, spot)
			|| block(p, vec2(108.0, 74.0), vec2(134.0, 50.0), ivec2(1), SIZE, spot)
			|| block(p, vec2(242.0, 74.0), vec2(50.0, 50.0), ivec2(3, 1), STEP, spot);
	} else {
		float left = screen.x - BESIDE + 8.0;
		block(p, vec2(left, 380.0), vec2(80.0, 44.0), ivec2(3, 2), TAB, spot)
			|| block(p, vec2(left, 288.0), vec2(80.0, 76.0), ivec2(3, 2), SLOT, spot)
			|| block(p, vec2(left, 130.0), vec2(240.0, 48.0), ivec2(1), SIZE, spot)
			|| block(p, vec2(left, 78.0), vec2(48.0, 50.0), ivec2(2, 1), ERASE, spot)
			|| block(p, vec2(left + 96.0, 78.0), vec2(48.0, 50.0), ivec2(3, 1), STEP, spot);
	}
	return spot;
}

#endif
