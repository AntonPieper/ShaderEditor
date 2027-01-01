#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

/// The ink: red, green and blue are its colour, alpha is how much there is.
///
/// Each frame takes the picture of the frame before and moves it a little
/// along the flow. Colour and amount are kept apart, so ink that fades gets
/// thinner and keeps its colour. Half the screen's size is enough for it,
/// and with 30 frames a second it is blurred half as often as with 60.
///
/// Before the first frame, and on every restart, it is what `seed.frag`
/// draws.

#pragma se pass scale=0.5 fps=30
#pragma se output initial="seed.frag"
// This pass's own picture of the frame before, read between pixels.
#pragma se input self frame=previous filter=linear
uniform sampler2D ink;
#pragma se input "flow.frag" filter=linear
uniform sampler2D flow;

#include <color/color.glsl>

uniform vec2 resolution; // size of this pass's picture in pixels
// Seconds since load; Adjust can make them, and the ink, go faster.
#pragma se control min=0.25 max=4.0
uniform float time;
uniform highp int frame; // how often this pass was drawn since load
uniform float timeDelta; // seconds since this pass was drawn last
uniform int pointerCount; // fingers on the screen now, 0..10
uniform vec3 pointers[10]; // x, y in pixels of this picture, and pressure

// How wide the two wandering drops are.
#pragma se control min=0.03 max=0.1
const float DROP_SIZE = 0.05;
const float FAST = 0.25; // the fastest flow, in short sides a second

void main(void) {
	float unit = min(resolution.x, resolution.y);

	// Move: what is here now was a little upstream a frame ago.
	vec2 v = (texture2D(flow, gl_FragCoord.xy / resolution).xy * 2.0 - 1.0) * FAST * unit;
	vec4 here = texture2D(ink, (gl_FragCoord.xy - v * timeDelta) / resolution);

	// Fade by one step of the 8 bits a channel has in every fourth
	// frame: full ink is gone after about 34 s. A smaller step in every
	// frame would round back to the same value and never fade.
	here.a -= step(mod(float(frame), 4.0), 0.5) / 255.0;

	// Add. Two drops wander slowly and let ink out, so the paper never
	// empties; each finger adds more where it is.
	vec3 hue = palette(0.03 * time, vec3(0.5), vec3(0.4), vec3(1.0), vec3(0.0, 0.25, 0.5));
	for (int i = 0; i < 2; ++i) {
		float k = float(i) * 3.0;
		vec2 drop = resolution * (0.5 + 0.35 * vec2(sin(0.31 * time + k), cos(0.19 * time + 2.0 * k)));
		float d = distance(gl_FragCoord.xy, drop) / (DROP_SIZE * unit);
		here = mix(here, vec4(hue, 1.0), 0.12 * exp(-d * d));
	}
	for (int i = 0; i < 10; ++i) {
		if (i >= pointerCount) {
			break;
		}
		float d = distance(gl_FragCoord.xy, pointers[i].xy) / (0.04 * unit);
		here = mix(here, vec4(hue.bgr, 1.0), 0.4 * exp(-d * d));
	}
	gl_FragColor = here;
}
