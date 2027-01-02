#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

/// #cellular-automaton #glow

// Sparks that live by the rules of Conway's Game of Life. One that dies
// leaves a glow, which spreads and fades. Touch to strike new ones.
// Change first: Adjust, then the colours at the end.
#include <noise/noise.glsl>

// The glow that is left after each step.
#pragma se control "Afterglow" min=0.9 max=0.99
const float FADE = 0.975;
const float CHARGE = 240.0; // steps until a strike has burnt out, up to 255
// The radius of a strike; 1 = the short side.
#pragma se control "Spark size" min=0.035 max=0.1
const float SIZE = 0.05;
// Seconds from one strike by itself to the next.
#pragma se control "Seconds between sparks" min=0.6 max=4.0
const float PAUSE = 1.2;

// One cell per 8 x 8 pixels, 20 steps a second. The picture before the
// first is this image: its bright spots are the first sparks.
#pragma se pass scale=0.125 fps=20
#pragma se output initial="textures/noise.png"
// What this shader drew last. Red is 1 for a live spark and less for a
// glow, blue is the glow, alpha the charge a spark has left.
#pragma se input self frame=previous
uniform sampler2D before;

uniform vec2 resolution; // size of the picture in cells
uniform float time; // seconds since load
uniform highp int frame; // steps since the start, from 0
uniform int pointerCount; // fingers on the screen now, 0..10
uniform vec3 pointers[10]; // x, y in cells, and pressure

vec4 cell(float x, float y) {
	return texture2D(before, (gl_FragCoord.xy + vec2(x, y)) / resolution);
}

void main(void) {
	vec4 old = cell(0.0, 0.0);
	float unit = min(resolution.x, resolution.y);
	vec2 p = (gl_FragCoord.xy - 0.5 * resolution) / unit;

	// The 8 neighbours: how many live (red is 1), the charge these have,
	// and how all of them glow.
	float count = 0.0;
	float charges = 0.0;
	float around = 0.0;
	for (int y = -1; y <= 1; ++y) {
		for (int x = -1; x <= 1; ++x) {
			if (x != 0 || y != 0) {
				vec4 c = cell(float(x), float(y));
				float lives = step(0.95, c.r);
				count += lives;
				charges += lives * c.a;
				around += c.b / 8.0;
			}
		}
	}

	// Conway's rule: born with 3 neighbours, lives on with 2 or 3. Here a
	// spark also has a charge that runs out, and a new one gets no more
	// than its parents have: a strike burns out, and nothing stays.
	float was = step(0.95, old.r);
	float born = (1.0 - was) * step(abs(count - 3.0), 0.5);
	float stays = was * step(abs(count - 2.5), 0.6);
	float charge = (born > 0.0 ? charges / count : old.a) - 1.0 / CHARGE;
	float glow = max(max(was, FADE * mix(old.b, around, 0.5)) - 1.0 / 255.0, 0.0);

	// A strike is a small cloud of new sparks: under every finger, and
	// now and then at a random place.
	float strike = 0.0;
	for (int i = 0; i < 10; ++i) {
		if (i >= pointerCount) {
			break;
		}
		strike = max(strike, step(distance(pointers[i].xy, gl_FragCoord.xy), SIZE * unit));
	}
	float number = floor(mod(time / PAUSE, 1000.0));
	vec2 place = vec2(hash21(vec2(number, 3.0)), hash21(vec2(number, 8.0)));
	if (fract(time / PAUSE) < 0.1) {
		strike = max(strike, step(distance(place * resolution, gl_FragCoord.xy), SIZE * unit));
	}
	float random = hash21(gl_FragCoord.xy + 17.0 * mod(float(frame), 500.0));
	float alive = (born + stays) * step(0.004, charge);

	if (strike > 0.0 && random > 0.6) {
		alive = 1.0;
		charge = 1.0;
	}

	// The first step reads the image: sparks in the middle of the screen.
	if (frame == 0) {
		alive = step(0.25 + 1.2 * length(p), old.r);
		charge = 1.0;
		glow = 0.0;
	}

	// A spark is white; a glow goes from light blue to violet to black.
	vec3 color = vec3(0.3 * glow + 0.25 * glow * glow, 0.75 * glow * glow * glow, glow);
	gl_FragColor = vec4(mix(color, vec3(1.0), alive), charge);
}
