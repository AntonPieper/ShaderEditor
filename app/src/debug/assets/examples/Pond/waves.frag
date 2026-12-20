#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

// The water: a height for every cell. Red and green hold it now, blue
// and alpha hold it one step ago; from the two follows the next.
// One step a draw, so fps= is the speed of the waves.
#pragma se target scale=0.083333 fps=30 initial="first.frag"
#pragma se input "waves.frag" frame=previous
uniform sampler2D water;

#include "height.glsl"
#include "../lib/noise.glsl"

uniform vec2 resolution; // size of this picture: the number of cells
uniform float time; // seconds since load
uniform float timeDelta; // seconds since this pass was drawn last
uniform int pointerCount; // fingers on the screen now, 0..10
uniform vec3 pointers[10]; // x, y in cells, and pressure

const float CALM = 0.993; // what a wave keeps of its speed in a step
const float EVERY = 5.0; // seconds from one drop to the next

float at(float x, float y) {
	// Past the edge the edge is read again: there the waves turn back.
	return unpack(texture2D(water, (gl_FragCoord.xy + vec2(x, y)) / resolution).rg);
}

void main(void) {
	vec4 here = texture2D(water, gl_FragCoord.xy / resolution);
	float now = unpack(here.rg);
	float old = unpack(here.ba);

	// How far the cells around lie above this one. The corners count
	// less, so that rings are round.
	float around = (4.0 * (at(1.0, 0.0) + at(-1.0, 0.0) + at(0.0, 1.0) + at(0.0, -1.0)) +
		at(1.0, 1.0) + at(-1.0, 1.0) + at(1.0, -1.0) + at(-1.0, -1.0) - 20.0 * now) / 6.0;
	// It goes on as it went, and is drawn to the height around it. A
	// factor of 0.5 or more would blow up.
	float next = now + CALM * (now - old) + 0.42 * around;
	next *= 0.999;

	// A drop falls when a new round begins.
	float turn = floor(time / EVERY);
	if (turn != floor((time - timeDelta) / EVERY)) {
		turn = mod(turn, 1000.0);
		vec2 spot = resolution * (0.12 + 0.76 * vec2(hash21(vec2(turn, 1.0)), hash21(vec2(turn, 2.0))));
		vec2 d = gl_FragCoord.xy - spot;
		next -= 0.6 * exp(-dot(d, d) / 4.0);
	}
	// A finger presses the water down.
	for (int i = 0; i < 10; ++i) {
		if (i >= pointerCount) {
			break;
		}
		vec2 d = gl_FragCoord.xy - pointers[i].xy;
		next = mix(next, -0.5, 0.6 * exp(-dot(d, d) / 5.0));
	}
	gl_FragColor = vec4(pack(next), here.rg);
}
