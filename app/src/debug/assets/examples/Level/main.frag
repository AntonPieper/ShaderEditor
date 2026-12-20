#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

// A spirit level. Stand the phone on an edge, on a shelf or a picture
// frame: a tube. Lay it flat: a round bubble. Green is level.
// Change LEVEL first, how exact is exact enough.
#pragma se input "steady.frag"
uniform sampler2D steady; // gravity without its tremble, see there

#include "../lib/digits.glsl"
#include "../lib/noise.glsl"
#include "../lib/pack.glsl"
#include "../lib/sdf.glsl"

const float LEVEL = 0.3; // degrees that still count as level
const float RANGE = 3.0; // degrees that bring the bubble two thirds of the way
const vec3 OFF = vec3(1.0, 0.56, 0.16); // the liquid while it is not level
const vec3 ON = vec3(0.35, 0.95, 0.5); // and when it is

uniform vec2 resolution; // size of the surface in pixels

float axis(float i) {
	return 32.0 * unpack(texture2D(steady, vec2((i + 0.5) / 3.0, 0.5)).rg) - 16.0;
}

// Glass with a liquid and a bubble in it. `glass` and `air` are the
// distances to the edge of either, `y` runs -1..1 from its foot to its top and
// `shine` 0..1 is a window mirrored in the glass.
vec3 vial(vec3 color, float glass, float air, float y, float shine, vec3 tint, float px) {
	color *= 1.0 - 0.7 * exp(-max(glass, 0.0) / 0.02); // its bed
	// The liquid glows where light leaves it, at the foot, and is deep
	// in the middle.
	vec3 liquid = tint * mix(0.5, 1.05, smoothstep(0.3, -1.0, y));
	liquid += 0.12 * tint.gbr * smoothstep(0.2, 1.0, y);
	liquid *= 0.3 + 0.7 * smoothstep(0.0, -0.03, glass);
	// The bubble: clear, with a dark rim where its wall is steep and a
	// bright line inside it.
	vec3 bubble = mix(tint, vec3(1.0), 0.55) * (0.85 - 0.2 * y);
	bubble *= 1.0 - 0.75 * smoothstep(-0.016, 0.0, air);
	bubble += 0.3 * smoothstep(0.006, 0.0, abs(air + 0.02));
	liquid = mix(liquid, bubble, smoothstep(px, -px, air));
	liquid += 0.5 * shine * smoothstep(-0.01, -0.05, glass);
	return mix(color, liquid, smoothstep(px, -px, glass));
}

void main(void) {
	float unit = min(resolution.x, resolution.y);
	vec2 p = (gl_FragCoord.xy - 0.5 * resolution) / unit;
	float px = 1.0 / unit;

	// Read. Gravity points up, along the phone's own axes: x to its right
	// edge, y to its top. A screen turned to landscape has them turned by
	// a quarter: with x up, the screen's right is the phone's -y.
	vec3 g = vec3(axis(0.0), axis(1.0), axis(2.0));
	if (resolution.x > resolution.y) {
		g.xy = (g.x < 0.0 ? -1.0 : 1.0) * vec2(-g.y, g.x);
	}
	bool sensor = dot(g, g) > 1.0; // it is 0 without one
	g = sensor ? normalize(g) : vec3(0.0, 0.0, 1.0);

	// Shape. Flat is less than 30 degrees from lying on the table; there
	// the tilt counts in both directions.
	bool lying = abs(g.z) > 0.866;
	vec2 tilt = degrees(asin(clamp(g.xy, -1.0, 1.0)));
	float angle = length(tilt);
	if (!lying) {
		// On an edge, turn the picture so that it stands upright on that
		// edge, whichever of the four it is, and measure from there.
		vec2 up = abs(g.x) > abs(g.y) ? vec2(sign(g.x), 0.0) : vec2(0.0, sign(g.y));
		mat2 turn = mat2(up.y, up.x, -up.x, up.y);
		p = turn * p;
		vec2 u = turn * g.xy;
		tilt = vec2(degrees(atan(u.x, u.y)), 0.0);
		angle = abs(tilt.x);
	}
	float level = smoothstep(LEVEL + 0.1, LEVEL, angle);
	vec3 tint = sensor ? mix(OFF, ON, level) : vec3(0.4); // grey knows nothing
	// The bubble goes to the higher side: fast at first, so that a small
	// tilt shows, then slower and slower towards the end of the glass.
	vec2 way = tilt / max(angle, 0.001) * (1.0 - exp(-angle / RANGE));

	// Draw. Below the true horizon the room is filled with the liquid's
	// colour: the wedge to the glass is the angle still to correct.
	vec3 color = vec3(0.04, 0.042, 0.05);
	vec2 q = p + vec2(0.0, 0.14);
	float lines;
	if (lying) {
		color += tint * (0.05 + 0.12 * level) * exp(-2.0 * length(q));
		float r = length(q);
		color = vial(color, r - 0.36, distance(q, 0.25 * way) - 0.1, q.y / 0.36,
			smoothstep(0.1, 0.0, abs(r / 0.36 - 0.83)) * smoothstep(0.3, 1.0, (0.8 * q.y - 0.6 * q.x) / max(r, 0.001)), tint, px);
		lines = min(abs(r - 0.115), abs(r - 0.24) + 0.001);
	} else {
		float a = radians(tilt.x);
		float under = -q.y * cos(a) - q.x * sin(a); // how far below the horizon
		color += tint * (0.13 + 0.07 * level) * exp(-0.9 * max(under, 0.0)) * smoothstep(-px, px, under);
		color += tint * 0.35 * smoothstep(0.0015 + px, 0.0015, abs(under));
		float air = sdRoundBox(q - vec2(0.29 * way.x, 0.012), vec2(0.1, 0.062), 0.062);
		color = vial(color, sdRoundBox(q, vec2(0.44, 0.095), 0.095), air, q.y / 0.095,
			smoothstep(0.12, 0.0, abs(q.y / 0.095 - 0.66)), tint, px);
		lines = max(min(abs(abs(q.x) - 0.115), abs(abs(q.x) - 0.2) + 0.001), abs(q.y) - 0.094);
	}
	color = mix(color, vec3(0.03), 0.85 * smoothstep(0.003 + px, 0.003, lines));

	// The angle, large: what one reads from two steps away.
	vec2 n = p - vec2(-0.02, lying ? 0.46 : 0.2);
	if (sensor && abs(n.y) < 0.15) { // nothing to work out elsewhere
		float ink = 0.22 * sdNumber(n / 0.22, angle, 1);
		float end = 0.11 * ((wholeDigits(floor(angle * 10.0 + 0.5) / 10.0) + 1.0) * 0.85 + 0.35);
		ink = min(ink, abs(distance(n, vec2(end + 0.035, 0.095)) - 0.024) + 0.006); // degrees
		color = mix(color, mix(vec3(0.93), ON, level), smoothstep(0.0135 + px, 0.0135 - px, ink));
	}

	color += (hash21(gl_FragCoord.xy) - 0.5) / 255.0; // against banding
	gl_FragColor = vec4(color, 1.0);
}
