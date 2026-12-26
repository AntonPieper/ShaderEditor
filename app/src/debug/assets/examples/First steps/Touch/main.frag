#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

/// #start #multitouch

// Every finger on the screen gets a ring, and the dots around it grow.
// Change first: the colours, or how far apart the dots are.
const vec3 BACK = vec3(0.05, 0.07, 0.12);
const vec3 DOT = vec3(0.25, 0.36, 0.52);
const vec3 FINGER = vec3(1.0, 0.62, 0.32);
const float GRID = 0.07; // from dot to dot; 1.0 is the screen's short side
const float RING = 0.13; // how large the ring around a finger is

uniform vec2 resolution; // size of the screen in pixels
uniform float time; // seconds since the start
uniform int pointerCount; // how many fingers are down, 0 to 10
uniform vec3 pointers[10]; // for each finger: x, y in pixels, and pressure

void main(void) {
	// This code runs once for every pixel. Where is this one? 0, 0 is the
	// middle of the screen, and dividing both by the same side keeps
	// circles round.
	float side = min(resolution.x, resolution.y);
	vec2 p = (gl_FragCoord.xy - 0.5 * resolution) / side;
	float pixel = 1.0 / side;

	// The dot this pixel belongs to: the middle of its square.
	vec2 middle = floor(p / GRID + 0.5) * GRID;

	// Without a finger slow waves spread from the middle: 0 is low, 1 high.
	float wave = 0.5 + 0.5 * sin(9.0 * length(middle) - time);

	// Go through the fingers. A loop needs a fixed end, so it counts to
	// 10 and stops early, after the last finger that is down.
	float near = 0.0; // 1 at a finger, 0 far from all of them
	float ring = 0.0; // 1 on the ring around a finger
	float free = 1.0; // 0 for the dots a ring would cut
	for (int i = 0; i < 10; ++i) {
		if (i >= pointerCount) {
			break;
		}
		vec2 finger = (pointers[i].xy - 0.5 * resolution) / side;
		float far = distance(middle, finger);
		near = max(near, 1.0 - smoothstep(0.17, 0.42, far));
		float edge = abs(distance(p, finger) - RING);
		ring = max(ring, 1.0 - smoothstep(0.007, 0.007 + pixel, edge));
		free = min(free, step(RING + 0.04, far));
	}

	// Draw: the dots over the background, the rings over both.
	float size = GRID * free * (0.05 + 0.13 * wave * wave + 0.24 * near);
	float inside = 1.0 - smoothstep(size - pixel, size, distance(p, middle));
	vec3 color = mix(BACK, mix(DOT * (0.5 + wave), FINGER, near), inside);
	color = mix(color, FINGER, ring);
	gl_FragColor = vec4(color, 1.0);
}
