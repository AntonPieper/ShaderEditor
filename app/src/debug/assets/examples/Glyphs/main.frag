#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

// Falling signs, in two passes: columns.frag decides, once for each
// sign, how bright it is and which; this file draws it with a few
// strokes of its own, no font. A finger lights the signs around it.
// Change first: COLOUR and ACROSS here, SPEED in columns.frag.
#pragma se target fps=15
// One pixel of this is one sign; read without blending.
#pragma se input "columns.frag"
uniform sampler2D columns;

#include "../lib/noise.glsl"

uniform vec2 resolution; // size of the screen in pixels
uniform float time; // seconds since load
uniform int pointerCount; // fingers on the screen now, 0..10
uniform vec3 pointers[10]; // x, y in pixels, and pressure

const vec3 GREEN = vec3(0.16, 0.85, 0.42);
const vec3 AMBER = vec3(1.00, 0.58, 0.14);
#define COLOUR GREEN
const float ACROSS = 21.0; // signs across the short side, 26 at most
const float GRID = 64.0; // size= of columns.frag

// How far p is from the line from a to b.
float stroke(vec2 p, vec2 a, vec2 b) {
	vec2 d = b - a;
	return distance(p, a + clamp(dot(p - a, d) / dot(d, d), 0.0, 1.0) * d);
}

// How far p, in 0..2 by 0..3, is from the strokes of sign number n.
float glyph(vec2 p, float n) {
	// An upright, sometimes short, and four bars, each there or not,
	// some of them half.
	float spine = floor(hash21(vec2(n, 1.0)) * 3.0);
	float foot = hash21(vec2(n, 2.0)) < 0.4 ? 1.0 : 0.0;
	float d = stroke(p, vec2(spine, foot), vec2(spine, 3.0));
	for (int i = 0; i < 4; ++i) {
		float y = float(i);
		float h = hash21(vec2(n, 10.0 + y));
		if (h > 0.45) {
			d = min(d, stroke(p, vec2(h > 0.85 ? 1.0 : 0.0, y), vec2(h < 0.6 ? 1.0 : 2.0, y)));
		}
	}
	// One slanting stroke makes it writing and not a circuit.
	float from = floor(hash21(vec2(n, 20.0)) * 3.0);
	float high = 1.0 + floor(2.0 * hash21(vec2(n, 21.0)));
	return min(d, stroke(p, vec2(from, high), vec2(2.0 - from, 0.0)));
}

void main(void) {
	// Signs from the left and from the top, the same size at every
	// quality; what does not fit on the screen is not seen.
	float size = min(resolution.x, resolution.y) / ACROSS;
	vec2 at = vec2(gl_FragCoord.x, resolution.y - gl_FragCoord.y) / size;
	vec4 here = texture2D(columns, (floor(at) + 0.5) / GRID);
	float light = here.r;
	float n = floor(here.g * 255.0 + 0.5);

	for (int i = 0; i < 10; ++i) {
		if (i >= pointerCount) {
			break;
		}
		vec2 finger = vec2(pointers[i].x, resolution.y - pointers[i].y) / size;
		float near = 1.0 - smoothstep(1.0, 4.5, distance(floor(at) + 0.5, finger));
		light = max(light, near);
		n = near > 0.0 ? mod(n + floor(mod(time, 60.0) * 8.0), 256.0) : n;
	}

	vec3 color = vec3(0.0);
	// Most of the screen is black: there nothing is drawn at all.
	if (light > 0.02) {
		vec2 p = (fract(at) - 0.5) / vec2(0.30, -0.27) + vec2(1.0, 1.5);
		float px = 1.0 / size / 0.30; // one pixel in the sign's units
		float ink = 1.0 - smoothstep(0.19 - px, 0.19 + px, glyph(p, n));
		color = ink * mix(COLOUR * light, vec3(0.85, 1.0, 0.92), here.b);
	}
	gl_FragColor = vec4(color, 1.0);
}
