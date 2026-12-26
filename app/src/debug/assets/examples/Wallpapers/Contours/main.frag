#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

/// #map #landscape #hills

// A hiking map of a land that creeps by. Every line is equally thin, on a
// cliff as on a plain: the distance to a line is the height left to climb
// divided by how steep it is. Change first: the sliders in Adjust.
// It moves a third of a pixel a picture, so ten a second look smooth.
#pragma se pass fps=10

#include <noise/noise.glsl>

uniform vec2 resolution; // size of the surface in pixels
uniform float time; // seconds since load

const vec3 PAPER = vec3(0.050, 0.060, 0.062);
const vec3 LOW = vec3(0.30, 0.31, 0.22); // lines in the valleys
const vec3 HIGH = vec3(0.86, 0.62, 0.38); // lines on the summits
const vec3 WATER = vec3(0.022, 0.065, 0.095);
const vec3 SHORE = vec3(0.27, 0.55, 0.66);
// Hills across the shorter side.
#pragma se control "Hills" min=0.8 max=3.0
const float ZOOM = 1.35;
// Height between two lines; the land is 0..1 high.
#pragma se control "Line spacing" min=0.02 max=0.1
const float STEP = 0.034;
// Everything below this height is water.
#pragma se control "Water level" min=0.2 max=0.5
const float LAKE = 0.37;
const float THIN = 0.0010; // half a line, as a share of the shorter side
const float SPEED = 0.005; // hills a second
const float WRAP = 64.0; // the land repeats after so many hills

// The direction the land rises in at a corner of the grid. An angle, as 0
// and 1 from the hash are then the same: rounding can not tear the land.
vec2 rise(vec2 corner, float wrap) {
	float a = 6.2831853 * hash21(mod(corner, wrap));
	return vec2(cos(a), sin(a));
}

// Gradient noise with its own slope: x is the height, about -0.7..0.7, yz
// how fast it grows along x and y. It repeats after `wrap` cells. Formula
// by Inigo Quilez, https://iquilezles.org/articles/gradientnoise/ (MIT).
vec3 ground(vec2 p, float wrap) {
	vec2 i = floor(p);
	vec2 f = fract(p);
	vec2 u = f * f * f * (f * (f * 6.0 - 15.0) + 10.0);
	vec2 du = 30.0 * f * f * (f * (f - 2.0) + 1.0);
	vec2 ga = rise(i, wrap);
	vec2 gb = rise(i + vec2(1.0, 0.0), wrap);
	vec2 gc = rise(i + vec2(0.0, 1.0), wrap);
	vec2 gd = rise(i + 1.0, wrap);
	float a = dot(ga, f);
	float b = dot(gb, f - vec2(1.0, 0.0));
	float c = dot(gc, f - vec2(0.0, 1.0));
	float k = a - b - c + dot(gd, f - 1.0);
	return vec3(a + u.x * (b - a) + u.y * (c - a) + u.x * u.y * k,
		ga + u.x * (gb - ga) + u.y * (gc - ga) + u.x * u.y * (ga - gb - gc + gd)
			+ du * (u.yx * k + vec2(b, c) - a));
}

// 1 on a line, 0 beside it. `climb` is the height left to the line, `steep`
// the slope; on flat ground, where a line has no place, it fades.
float line(float climb, float steep, float wide, float px) {
	float off = climb / max(steep, 0.02);
	return (1.0 - smoothstep(max(wide - px, 0.0), wide + px, off)) * smoothstep(0.0, 0.06, steep);
}

// How far h is from the next multiple of `every`.
float left(float h, float every) {
	return abs(fract(h / every + 0.5) - 0.5) * every;
}

void main(void) {
	float unit = min(resolution.x, resolution.y);
	vec2 p = (gl_FragCoord.xy - 0.5 * resolution) / unit;
	float px = 0.7 / unit;

	// Taken modulo WRAP before it is added: `time` grows for days.
	vec2 q = ZOOM * p + vec2(mod(SPEED * time, WRAP) + 3.0, 7.0);
	// Three sizes of hill. The slope of a smaller one is as much steeper.
	vec3 land = 0.60 * ground(q, WRAP);
	land += 0.20 * ground(2.0 * q + 0.5, 2.0 * WRAP) * vec3(1.0, 2.0, 2.0);
	land += 0.07 * ground(4.0 * q + 0.2, 4.0 * WRAP) * vec3(1.0, 4.0, 4.0);
	float h = land.x + 0.5;
	float steep = ZOOM * length(land.yz);

	// Paper, with light on the slopes that face the top left.
	float sunny = dot(land.yz, vec2(0.7, -0.7));
	vec3 color = PAPER * (0.8 + 0.7 * h) * (1.0 + 0.35 * sunny);
	vec3 ink = mix(LOW, HIGH, smoothstep(LAKE, 0.8, h));
	float thin = line(left(h, STEP), steep, THIN, px);
	float bold = line(left(h, 5.0 * STEP), steep, 1.9 * THIN, px);
	color = mix(color, ink, max(0.55 * thin, 0.9 * bold));

	// The lakes cover the lines, and the shore is a line of its own.
	float wet = 1.0 - smoothstep(-px, px, (h - LAKE) / max(steep, 0.02));
	color = mix(color, WATER * (1.0 - 1.5 * (LAKE - h)), wet);
	color = mix(color, SHORE, 0.8 * line(abs(h - LAKE), steep, 1.4 * THIN, px));

	color += (hash21(gl_FragCoord.xy) - 0.5) / 255.0;
	gl_FragColor = vec4(color, 1.0);
}
