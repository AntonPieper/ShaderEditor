#version 300 es
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

/// #multitouch

// Every finger on the screen gets a ring, and the dots around it grow.
// The ring leans the way the finger goes. A tap changes the colour, a swipe
// how far apart the dots are.
// Change first: the colours, or how far apart the dots are.
//
// The library touch knows the fingers: finger(0) to finger(9). It keeps
// them in a pass of its own, lib/touch/touch.frag.
const vec3 BACK = vec3(0.05, 0.07, 0.12);
const vec3 DOTS[3] = vec3[3](vec3(0.25, 0.36, 0.52), vec3(0.2, 0.45, 0.38),
	vec3(0.46, 0.28, 0.5));
const vec3 FINGER = vec3(1.0, 0.62, 0.32);
const float GRID = 0.07; // from dot to dot; 1.0 is the screen's short side
const float RING = 0.13; // how large the ring around a finger is

uniform vec2 resolution; // size of the screen in pixels
uniform float time; // seconds since the start
out vec4 pixelColor;

#include <touch/touch.glsl>

void main(void) {
	// This code runs once for every pixel. Where is this one? 0, 0 is the
	// middle of the screen, and dividing both by the same side keeps
	// circles round.
	float side = min(resolution.x, resolution.y);
	vec2 p = (gl_FragCoord.xy - 0.5 * resolution) / side;
	float pixel = 1.0 / side;

	// What the fingers did so far: each tap and each swipe is counted.
	Finger fingers[10];
	int taps = 0, swipes = 0;
	for (int i = 0; i < 10; ++i) {
		fingers[i] = finger(i);
		taps += int(fingers[i].taps);
		swipes += int(fingers[i].swipes);
	}
	float grid = swipes % 2 == 0 ? GRID : 1.6 * GRID;
	vec3 dots = DOTS[taps % 3];

	// The dot this pixel belongs to: the middle of its square.
	vec2 middle = floor(p / grid + 0.5) * grid;

	// Without a finger slow waves spread from the middle: 0 is low, 1 high.
	float wave = 0.5 + 0.5 * sin(9.0 * length(middle) - time);

	float near = 0.0; // 1 at a finger, 0 far from all of them
	float ring = 0.0; // 1 on the ring around a finger
	float free = 1.0; // 0 for the dots a ring would cut
	for (int i = 0; i < 10; ++i) {
		if (!fingers[i].down) {
			continue;
		}
		vec2 at = (fingers[i].at - 0.5) * resolution / side;
		float far = distance(middle, at);
		near = max(near, 1.0 - smoothstep(0.17, 0.42, far));
		// The faster, the longer the ring is stretched along the way.
		vec2 speed = fingers[i].speed * resolution / side;
		float fast = length(speed);
		vec2 way = fast > 0.001 ? speed / fast : vec2(1.0, 0.0);
		vec2 from = p - at;
		from -= way * dot(from, way) * min(0.12 * fast, 0.4);
		float edge = abs(length(from) - RING);
		ring = max(ring, 1.0 - smoothstep(0.007, 0.007 + pixel, edge));
		free = min(free, step(RING + 0.04, far));
	}

	// Draw: the dots over the background, the rings over both.
	float size = grid * free * (0.05 + 0.13 * wave * wave + 0.24 * near);
	float inside = 1.0 - smoothstep(size - pixel, size, distance(p, middle));
	vec3 color = mix(BACK, mix(dots * (0.5 + wave), FINGER, near), inside);
	color = mix(color, FINGER, ring);
	pixelColor = vec4(color, 1.0);
}
