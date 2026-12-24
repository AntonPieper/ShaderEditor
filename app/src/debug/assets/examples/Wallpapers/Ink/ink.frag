#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

// The ink, at half size: soft ink needs no more. Before the first frame,
// and on every restart, it is what seed.frag draws. Drawn at most 60
// times a second, also on a screen of 120, as it adds and fades ink by
// the frame.
#pragma se pass scale=0.5 fps=60
#pragma se output initial="seed.frag"
// This pass's own picture of the frame before, read between pixels as
// the ink moves less than a pixel a frame.
#pragma se input self frame=previous filter=linear
uniform sampler2D ink;

#include <noise/noise.glsl>
#include <color/color.glsl>

uniform vec2 resolution; // size of this pass's picture in pixels
// Seconds since load; Adjust can make them, and the ink, go faster.
#pragma se control min=0.25 max=4.0
uniform float time;
uniform int frame; // how often this pass was drawn since load
uniform float timeDelta; // seconds since this pass was drawn last
uniform vec3 gravity; // m/s^2 along the phone's axes; 0 without the sensor
uniform int pointerCount; // fingers on the screen now, 0..10
uniform vec3 pointers[10]; // x, y in pixels of this picture, and pressure

// How many swirls, and how wide the two wandering drops are.
#pragma se control min=1.0 max=5.0
const float SWIRLS = 2.0;
#pragma se control min=0.03 max=0.1
const float DROP_SIZE = 0.05;

// A flow that swirls but never piles ink up: the curl of slow noise.
// One octave of value noise is enough here and four times cheaper than
// fbm, which matters at every pixel of every frame.
vec2 flow(vec2 p) {
	float e = 0.02;
	float dx = valueNoise(p + vec2(e, 0.0)) - valueNoise(p - vec2(e, 0.0));
	float dy = valueNoise(p + vec2(0.0, e)) - valueNoise(p - vec2(0.0, e));
	return vec2(dy, -dx) / (2.0 * e);
}

void main(void) {
	float unit = min(resolution.x, resolution.y);
	vec2 p = gl_FragCoord.xy / unit;

	// Read and shape. Downhill is against gravity, along the phone's
	// axes; in landscape the screen's axes are the phone's turned.
	vec2 down = -gravity.xy / 9.81;
	if (resolution.x > resolution.y) {
		down = (gravity.x < 0.0 ? -1.0 : 1.0) * vec2(-down.y, down.x);
	}
	// Speed in pixels of this picture per sixtieth of a second. A frame
	// moves the ink by the time it took, so the ink flows as fast where
	// fewer frames are drawn.
	vec2 v = 0.6 * flow(SWIRLS * p + 0.02 * time) + 0.6 * down;
	v *= 60.0 * timeDelta;

	// Move: what is here now was a little upstream a frame ago.
	vec3 color = texture2D(ink, (gl_FragCoord.xy - v) / resolution).rgb;
	// Fade by one step of the 8 bits a channel has in every fourth frame:
	// full ink is gone after about 17 s. A smaller step in every frame
	// would round back to the same value and never fade.
	color = max(color - step(mod(float(frame), 4.0), 0.5) / 255.0, 0.0);

	// Add. Two drops wander slowly and let ink out, so the paper never
	// empties; each finger adds more where it is.
	vec3 hue = palette(0.03 * time, vec3(0.5), vec3(0.4), vec3(1.0),
		vec3(0.0, 0.25, 0.5));
	for (int i = 0; i < 2; ++i) {
		float k = float(i) * 3.0;
		vec2 drop = resolution * (0.5 + 0.35 * vec2(sin(0.11 * time + k),
			cos(0.07 * time + 2.0 * k)));
		color += 0.04 * hue * exp(-pow(distance(gl_FragCoord.xy, drop) / (DROP_SIZE * unit), 2.0));
	}
	for (int i = 0; i < 10; ++i) {
		if (i >= pointerCount) {
			break;
		}
		color += 0.2 * hue.bgr * exp(-pow(distance(gl_FragCoord.xy, pointers[i].xy) / (0.04 * unit), 2.0));
	}

	gl_FragColor = vec4(min(color, 1.0), 1.0);
}
