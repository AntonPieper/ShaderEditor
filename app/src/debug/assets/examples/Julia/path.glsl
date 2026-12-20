#ifndef PATH_GLSL
#define PATH_GLSL

// Where the constant walks by itself. The shapes are richest along the
// edge of the Mandelbrot set: inside it they are plain blobs, far outside
// only dust. Its large heart-shaped edge has this formula; a hair further
// out, at AWAY times its size, the sets open into spirals. The walk goes
// to and fro on the left part of the heart, where they fill the screen.
const float WALK = 300.0; // seconds there and back
const float AWAY = 1.02;

vec2 path(float time) {
	// The time within one walk, so it stays exact after days.
	float there = 0.5 - 0.5 * cos(6.2831853 * (mod(time, WALK) / WALK + 0.12));
	float a = 6.2831853 * mix(0.29, 0.71, there);
	return AWAY * (0.5 * vec2(cos(a), sin(a)) - 0.25 * vec2(cos(2.0 * a), sin(2.0 * a)));
}

#endif
