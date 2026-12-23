#version 300 es
precision highp float;
precision highp int;

// The memory of the toolbox: what is chosen and what the fingers do, a
// few pixels that this file hands on to itself from frame to frame.
#pragma se target size=12x1

#pragma se input "controls.frag" frame=previous
uniform sampler2D controls;
#pragma se input "matter.frag" frame=previous
uniform sampler2D matter;

#include "controls.glsl"
#include "layout.glsl"
#include "cell.glsl"

uniform vec2 resolution; // size of this picture
uniform int frame;
uniform vec4 mouse; // x, y of the first finger; w > 0 in the frame it came down
uniform int pointerCount;
uniform vec3 pointers[10];

out vec4 pixel;

// The first of several parts that lie from `first` on, or -1.
int among(int part, int first, int count) {
	return part >= first && part < first + count ? part - first : -1;
}

void press(inout Controls c, int part) {
	bool wasOpen = c.menu;
	c.held = part;
	c.menu = wasOpen && part >= SHEET && !(part >= TAB && part < VIEWS);
	if (wasOpen && part == ROOM) {
		c.held = SHEET; // a touch beside the menu only closes it
	}
	int i;
	if ((i = among(part, TAB, 6)) >= 0) {
		c.tab = i;
	} else if ((i = among(part, SLOT, 6)) >= 0) {
		c.material = 1 + c.tab * 6 + i;
		c.tool = DRAWS;
	} else if ((i = among(part, VIEWS, 3)) >= 0) {
		c.view = i;
	} else if ((i = among(part, SPEEDS, 3)) >= 0) {
		c.speed = i;
	} else if ((i = among(part, PULLS, 2)) >= 0) {
		c.tilts = i > 0;
	} else if (part == ERASE) {
		c.tool = c.tool == ERASES ? DRAWS : ERASES;
	} else if (part == INSPECT) {
		c.tool = c.tool == INSPECTS ? DRAWS : INSPECTS;
	} else if (part == STEP) {
		c.paused = true;
		c.command = ONE_STEP;
	} else if (part == PAUSE) {
		c.paused = !c.paused;
	} else if (part == MENU) {
		c.menu = !wasOpen;
	} else if (part == WIPE || part == AGAIN) {
		c.command = part == WIPE ? EMPTY : BEGIN;
		c.menu = false;
	}
}

void main() {
	int i = int(gl_FragCoord.x);
	Controls c = readControls();
	if (frame == 0) {
		c = Controls(1, 0, DRAWS, 12.0, false, NORMAL, 2, false, false, NOTHING, 0, 0);
	}
	ivec2 cells = textureSize(matter, 0);
	vec2 screen = screenIn(vec2(cells));
	vec2 finger = mouse.xy / resolution;

	c.command = 0;
	if (mouse.w > 0.0) {
		press(c, spotAt(finger * screen, screen, c.menu).part);
	} else if (pointerCount == 0) {
		c.held = NOTHING;
	}
	if (c.held == SIZE) {
		// The knob takes the middle of the finger, along the whole track.
		float track = screen.y >= screen.x ? 175.0 : screen.x - BESIDE + 128.0;
		float reach = screen.y >= screen.x ? 45.0 : 92.0;
		float along = clamp((finger.x * screen.x - track) / reach * 0.5 + 0.5, 0.0, 1.0);
		c.size = floor(mix(2.0, 40.0, along * along) + 0.5);
	}
	int before = frame == 0 ? 0 : c.fingers;
	c.fingers = c.held == ROOM ? max(1, min(pointerCount, FINGERS)) : 0;

	// What lies under the finger, for the line at the top.
	ivec4 found = ivec4(0);
	if (c.held == ROOM) {
		Cell under = unpack(texelFetch(matter, ivec2(finger * vec2(cells)), 0));
		found = ivec4(under.id, under.heat & 255, under.heat >> 8, c.tool == INSPECTS || under.id != 0);
	}

	ivec4 state;
	if (i == 0) {
		state = ivec4(c.material, c.tab, c.tool, c.size);
	} else if (i == 1) {
		state = ivec4(c.paused, c.view, c.speed, c.tilts);
	} else if (i == 2) {
		state = ivec4(c.menu, c.held, c.command, c.fingers);
	} else if (i == 3) {
		state = found;
	} else {
		// Where the fingers are, then where they were. When their number
		// changes nobody knows which is which: they begin where they are.
		int k = (i - 4) % FINGERS;
		vec2 at = k < pointerCount ? pointers[k].xy / resolution : finger;
		ivec2 now = ivec2(clamp(at, 0.0, 1.0) * 65535.0);
		state = i >= 4 + FINGERS && before == c.fingers && mouse.w <= 0.0
			? stateAt(4 + k)
			: ivec4(now.x >> 8, now.x & 255, now.y >> 8, now.y & 255);
	}
	pixel = vec4(state) / 255.0;
}
