#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

// The scene without any glow: two strings of paper lanterns over a lake
// at dusk, some lit and some not. Change first: Adjust.
#include <noise/noise.glsl>

// The paper of a lit lantern.
#pragma se control "Lantern colour"
const vec3 LIT = vec3(1.0, 0.6, 0.24);
// From lantern to lantern; 1 = the short side.
#pragma se control "Lantern spacing" min=0.15 max=0.4
const float SPACING = 0.21;

uniform vec2 resolution; // size of this pass's picture in pixels
uniform float time; // seconds since load
uniform vec2 touch; // last touch in pixels; 0,0 before any

// Paint a lantern of radius r with its middle at c over color. Level is
// its light: 1 is the brightest, 0 is out.
vec3 lantern(vec3 color, vec2 p, vec2 c, float r, float level) {
	vec2 q = (p - c) / r;
	float soft = 1.0 / (r * min(resolution.x, resolution.y)); // a pixel
	// A ball, a little flat, with a dark cap at the top and the bottom.
	float ball = length(q * vec2(1.0, 1.15));
	float cap = max(abs(q.x) - 0.4, abs(abs(q.y) - 0.87) - 0.1);
	// The flame stands low; the paper around it is the brightest.
	float flame = 1.0 - 0.4 * smoothstep(0.0, 1.2, length(q + vec2(0.0, 0.25)));
	float ribs = 0.94 + 0.06 * cos(q.y * 22.0);
	vec3 paper = mix(vec3(0.16, 0.1, 0.12), LIT * flame + 0.2 * flame * flame * flame, level);
	color = mix(color, paper * ribs, 1.0 - smoothstep(1.0 - soft, 1.0 + soft, ball));
	return mix(color, vec3(0.03, 0.02, 0.04), 1.0 - smoothstep(-soft, soft, cap));
}

// What the lake shows of a light at x: a streak towards us, broken by
// the ripples, narrow and bright at the shore, where depth is 0.
vec3 streak(vec2 p, float x, float depth, float size, float level) {
	if (depth <= 0.0 || level < 0.5) {
		return vec3(0.0);
	}
	// Ripples look closer together far away; 50 x sets each streak apart.
	float row = 130.0 * depth / (0.7 + depth) + 50.0 * x;
	float width = size * (0.011 + 0.022 * depth);
	float off = (p.x - x) / width + 0.7 * sin(1.7 * row + 1.1 * time);
	float gaps = smoothstep(-0.9, 0.7, sin(2.9 * row - 1.7 * time) + sin(1.1 * row + time));
	return 1.6 * level * exp(-off * off - 2.6 * depth) * gaps * LIT;
}

// Paint a string at the height y with a lantern every SPACING * size; in
// the lake, where depth is above 0, its streaks.
vec3 lanterns(vec3 color, vec2 p, float depth, float y, float size, float seed) {
	float sag = 0.25 * size;
	float r = 0.055 * size;
	float below = y + sag * p.x * p.x - p.y; // how far under the wire
	if (depth <= 0.0 && (below < -0.01 || below > 4.0 * r)) {
		return color;
	}
	float gap = SPACING * size;
	// Only the lantern of this pixel's own stretch can cover it.
	float i = floor(p.x / gap + seed);
	float sway = 0.006 * size * sin(0.9 * time + 2.0 * i);
	float x = (i + 0.5 - seed) * gap + sway;
	// About two in three are lit, each as bright as its number says.
	float random = hash21(vec2(i + 50.0, 10.0 * seed));
	float level = random < 0.35 ? 0.15 : 0.7 + 0.3 * random;
	if (depth > 0.0) {
		return color + streak(p, x, depth, size, level);
	}
	color = mix(color, vec3(0.03, 0.02, 0.04), 1.0 - smoothstep(0.001, 0.004, abs(below)));
	return lantern(color, p, vec2(x, y + sag * x * x - 1.25 * r), r, level);
}

void main(void) {
	float unit = min(resolution.x, resolution.y);
	vec2 p = (gl_FragCoord.xy - 0.5 * resolution) / unit;
	float top = 0.5 * resolution.y / unit;
	float shore = -0.36 * top;

	// Below the shore lies the lake: it mirrors the sky, a little darker.
	float depth = max(shore - p.y, 0.0);
	vec2 sky = vec2(p.x, p.y + 1.75 * depth);
	// The sky, from the last light at the shore up to the night.
	float up = (sky.y - shore) / (top - shore);
	vec3 color = mix(vec3(0.34, 0.17, 0.22), vec3(0.07, 0.07, 0.17), smoothstep(0.0, 0.45, up));
	color = mix(color, vec3(0.02, 0.025, 0.07), smoothstep(0.3, 1.0, up));
	// A star in one of 40 squares of the sky, brighter the higher.
	float star = hash21(floor(sky * 26.0) + 300.0);
	vec2 spot = fract(sky * 26.0) - 0.3 - 0.4 * vec2(fract(star * 91.0), fract(star * 57.0));
	float dotted = 1.0 - smoothstep(0.02, 0.06, length(spot));
	color += 0.5 * step(0.975, star) * smoothstep(0.2, 0.9, up) * dotted;
	float hills = shore + 0.1 + 0.03 * sin(2.6 * sky.x + 1.0) + 0.015 * sin(7.0 * sky.x);
	color = mix(color, vec3(0.04, 0.035, 0.08), 1.0 - smoothstep(hills, hills + 0.004, sky.y));
	color *= depth > 0.0 ? 0.75 - 0.3 * depth / (top + shore) : 1.0;
	color = lanterns(color, p, depth, 0.1 * top, 0.62, 0.3);
	color = lanterns(color, p, depth, 0.45 * top, 1.0, 0.5);
	// The one you hang up yourself stays where the finger left it.
	if (touch != vec2(0.0)) {
		vec2 finger = (touch - 0.5 * resolution) / unit;
		color += streak(p, finger.x, min(shore, finger.y) - p.y, 1.3, 1.0);
		color = lantern(color, p, finger, 0.07, 1.0);
	}
	gl_FragColor = vec4(color, 1.0);
}
