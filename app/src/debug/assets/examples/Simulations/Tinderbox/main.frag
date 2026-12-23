#version 300 es
precision highp float;
precision highp int;

// Tinderbox: a box of sand, water, fire, wires and dynamite. Choose a
// material below and draw. This file puts the picture together; what
// happens is in matter.frag, and every material in materials.glsl.
#pragma se target fps=60

#pragma se input "matter.frag"
uniform sampler2D matter;
#pragma se input "world.frag"
uniform sampler2D world;
#pragma se input "light.frag" filter=linear
uniform sampler2D lamp;
#pragma se input "haze.frag" filter=linear
uniform sampler2D haze;
#pragma se input "table.frag"
uniform sampler2D table;
#pragma se input "words.frag" filter=linear
uniform sampler2D words;
#pragma se input "controls.frag"
uniform sampler2D controls;

#include "cell.glsl"
#include "materials.glsl"
#include "table.glsl"
#include "look.glsl"
#include "layout.glsl"
#include "controls.glsl"
#include "labels.glsl"
#include "icons.glsl"

uniform vec2 resolution; // size of the screen in pixels

out vec4 pixel;

const vec3 PANEL = vec3(0.075, 0.135, 0.15);
const vec3 RAISED = vec3(0.125, 0.205, 0.22);
const vec3 TEXT = vec3(0.95, 0.91, 0.83);
const vec3 QUIET = vec3(0.62, 0.7, 0.69);
const vec3 CHOSEN = vec3(0.98, 0.72, 0.27);

float dot_; // a pixel of the screen in units

// How much of a pixel a shape covers, from the distance to its edge.
float cover(float d) {
	return clamp(0.5 - d / dot_, 0.0, 1.0);
}

// A word around p = 0, with capitals `high` units high.
float text(vec2 p, int word, float high) {
	vec2 q = p / high * 20.0 + vec2(128.0, 18.0);
	if (any(lessThan(q, vec2(1.0))) || any(greaterThan(q, vec2(255.0, 31.0)))) {
		return 0.0;
	}
	float d = 0.4 - 0.4 * texture(words, (q + vec2(word / 32 * 256, word % 32 * 32)) / 1024.0).r;
	return cover((d - 0.075) * high);
}

// The room behind everything.
vec3 roomAt(vec2 p, vec2 screen, int view) {
	ivec2 cells = textureSize(world, 0);
	ivec2 at = ivec2(p / screen * vec2(cells));
	if (!within(at, roomOf(cells))) {
		return PANEL; // the last cell of the edge is cut
	}
	vec4 here = texelFetch(world, at, 0);
	if (view != NORMAL) {
		return here.rgb;
	}
	vec2 uv = p / screen;
	vec3 glow = texture(lamp, uv).rgb;
	vec4 mist = texture(haze, uv);
	vec3 air = mix(vec3(0.045, 0.075, 0.095), vec3(0.075, 0.13, 0.16), uv.y);
	vec3 rgb = mix(air, here.rgb, here.a);
	rgb = rgb * (0.88 + 0.75 * glow) + 0.34 * glow * (1.0 - 0.6 * here.a);
	float veil = min(1.5 * mist.a, 0.85);
	return mix(rgb, mist.rgb / max(mist.a, 0.01) * (0.72 + 0.8 * glow), veil * (1.0 - 0.45 * here.a));
}

// A piece of a material, made of the same grains as in the room.
vec3 sample_(int id, vec2 p) {
	ivec2 at = ivec2(floor(p / 2.0)) + 40;
	vec4 dice = roll(at, id);
	Cell c = Cell(id, id == LAVA ? 1050 : id == FIRE ? 1300 : 293, int(dice.x * 16.0), id == LAMP ? 25 : id == PLANT ? 1 : id == SPRING ? WATER : 0);
	if (id == WARM || id == CHILL) {
		float wave = p.y + 2.5 * sin(0.35 * p.x);
		return about(id, LOOK).rgb * (fract(wave / 9.0) < 0.45 ? 1.0 : 0.45);
	}
	vec4 seen = looks(c, at, bvec2(p.y > 14.0, p.y < -14.0));
	if (isGas(about(id, BODY))) {
		float cloud = dice.y < 0.75 - 0.028 * length(p) ? 1.0 : 0.3;
		return mix(PANEL * 0.6, seen.rgb, cloud);
	}
	return mix(PANEL * 0.6, seen.rgb, seen.a);
}

void paint(inout vec3 rgb, vec3 colour, float much) {
	rgb = mix(rgb, colour, much);
}

void slot(inout vec3 rgb, Spot s, Controls c) {
	int id = 1 + c.tab * 6 + s.part - SLOT;
	bool isChosen = id == c.material && c.tool == DRAWS;
	vec2 p = s.at - vec2(0.0, 11.0);
	float d = box(p, vec2(25.0, 18.0), 8.0);
	if (isChosen) {
		paint(rgb, CHOSEN, cover(d - 4.5));
		paint(rgb, PANEL, cover(d - 2.2));
	}
	if (d < 1.0) {
		paint(rgb, sample_(id, p), cover(d));
	}
	paint(rgb, isChosen ? TEXT : QUIET, text(s.at + vec2(0.0, 20.0), id, id == GUNPOWDER ? 7.4 : 8.4));
}

void slider(inout vec3 rgb, Spot s, Controls c) {
	float reach = s.size.x > 200.0 ? 92.0 : 45.0;
	float along = clamp(s.at.x / reach * 0.5 + 0.5, 0.0, 1.0);
	float at = (sqrt((c.size - 2.0) / 38.0) * 2.0 - 1.0) * reach;
	float wedge = distance(s.at, vec2(clamp(s.at.x, -reach, reach), 0.0)) - mix(1.5, 7.0, along);
	paint(rgb, s.at.x < at ? QUIET : RAISED * 1.35, cover(wedge));
	float knob = length(s.at - vec2(at, 0.0));
	paint(rgb, PANEL, cover(knob - 13.0));
	paint(rgb, TEXT, cover(knob - 10.5));
}

void button(inout vec3 rgb, Spot s, Controls c) {
	bool isOn = s.part == ERASE && c.tool == ERASES || s.part == INSPECT && c.tool == INSPECTS
		|| s.part == MENU && c.menu || s.part == PAUSE && c.paused;
	float d = box(s.at, vec2(21.0, 21.0), 10.0);
	if (isOn) {
		paint(rgb, CHOSEN, cover(d));
	} else if (c.held == s.part) {
		paint(rgb, RAISED, cover(d));
	}
	paint(rgb, isOn ? PANEL * 0.6 : TEXT, cover(icon(s.part, s.at, c.paused)));
}

// One of several to choose from, in the menu.
void choice(inout vec3 rgb, Spot s, int word, bool isChosen) {
	if (isChosen) {
		paint(rgb, CHOSEN, cover(box(s.at, s.size * 0.5 - vec2(2.0, 9.0), 8.0)));
	}
	paint(rgb, isChosen ? PANEL * 0.6 : TEXT, text(s.at, word, 9.4));
}

void sheet(inout vec3 rgb, vec2 p, vec2 screen, Controls c) {
	vec2 q = p - sheetIn(screen);
	float d = box(q - 0.5 * SHEET_SIZE, 0.5 * SHEET_SIZE, 16.0);
	rgb *= 1.0 - 0.55 * smoothstep(26.0, 0.0, d + 6.0);
	if (d > 1.0) {
		return;
	}
	paint(rgb, PANEL, cover(d));
	for (int row = 0; row < 3; ++row) { // what the choices lie in
		paint(rgb, RAISED * 1.12, cover(box(q - vec2(226.0, 200.0 - 54.0 * float(row)), vec2(139.0, 19.0), 10.0)));
	}
	Spot s = spotAt(p, screen, true);
	if (s.part >= VIEWS && s.part < SPEEDS) {
		choice(rgb, s, VIEW + 1 + s.part - VIEWS, c.view == s.part - VIEWS);
	} else if (s.part >= SPEEDS && s.part < PULLS) {
		choice(rgb, s, SPEED + 1 + s.part - SPEEDS, c.speed == s.part - SPEEDS);
	} else if (s.part >= PULLS) {
		choice(rgb, s, GRAVITY + 1 + s.part - PULLS, c.tilts == s.part > PULLS);
	} else if (s.part == WIPE || s.part == AGAIN) {
		paint(rgb, RAISED * 1.12, cover(box(s.at, s.size * 0.5 - vec2(4.0, 4.0), 10.0)));
		paint(rgb, TEXT, text(s.at, s.part == WIPE ? CLEAR : DEMO, 9.4));
	}
	paint(rgb, QUIET, text(q - vec2(46.0, 200.0), VIEW, 9.4));
	paint(rgb, QUIET, text(q - vec2(46.0, 146.0), SPEED, 9.4));
	paint(rgb, QUIET, text(q - vec2(46.0, 92.0), GRAVITY, 9.4));
}

// What lies under the finger and how hot it is, at the top of the room.
void found(inout vec3 rgb, vec2 p) {
	ivec4 it = stateAt(3);
	float d = box(p - vec2(84.0, 0.0), vec2(84.0, 16.0), 16.0);
	if (it.w == 0 || d > 1.0) {
		return;
	}
	paint(rgb, PANEL, 0.92 * cover(d));
	paint(rgb, TEXT, text(p - vec2(48.0, 0.0), it.x, 10.0));
	int celsius = it.y + it.z * 256 - 273;
	int left = abs(celsius);
	vec2 q = p - vec2(130.0, 0.0);
	paint(rgb, CHOSEN, text(q - vec2(19.0, 0.0), CELSIUS, 10.0));
	for (int i = 0; i < 4 && (left > 0 || i == 0); ++i) {
		paint(rgb, CHOSEN, text(q, DIGITS + left % 10, 10.0));
		left /= 10;
		q.x += 8.4;
	}
	if (celsius < 0) {
		paint(rgb, CHOSEN, text(q, MINUS, 10.0));
	}
}

void main() {
	Controls c = readControls();
	vec2 screen = screenIn(vec2(textureSize(matter, 0)));
	vec2 p = gl_FragCoord.xy / resolution * screen;
	dot_ = screen.x / resolution.x;
	Spot s = spotAt(p, screen, false);
	vec3 rgb = PANEL;
	if (s.part == ROOM) {
		rgb = roomAt(p, screen, c.view);
		found(rgb, p - vec2(12.0, screen.y - 58.0));
		if (c.held == ROOM && c.command == 0) {
			float ring = distance(p, strokeOf(0).xy * screen) - c.size;
			paint(rgb, TEXT, 0.6 * cover(abs(ring) - 0.6));
		}
		if (c.held == SIZE) {
			vec4 room = roomIn(screen);
			float ring = distance(p, 0.5 * (room.xy + room.zw)) - c.size;
			paint(rgb, TEXT, 0.25 * cover(ring) + 0.75 * cover(abs(ring) - 0.8));
		}
	} else if (s.part >= SLOT) {
		slot(rgb, s, c);
	} else if (s.part >= TAB) {
		bool isOpen = s.part - TAB == c.tab;
		paint(rgb, isOpen ? TEXT : QUIET, text(s.at, GROUPS + s.part - TAB, 9.0));
		paint(rgb, CHOSEN, isOpen ? cover(box(s.at + vec2(0.0, 15.0), vec2(14.0, 1.5), 1.5)) : 0.0);
	} else if (s.part == SIZE) {
		slider(rgb, s, c);
	} else if (s.part != NOTHING) {
		button(rgb, s, c);
	}
	if (c.menu) {
		sheet(rgb, p, screen, c);
	}
	pixel = vec4(rgb, 1.0);
}
