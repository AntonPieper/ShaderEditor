#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

// How far the tube is turned, in one pixel: red and green the angle, blue
// and alpha the angle of the finger a frame ago. Both are 0..1 of a full
// turn; 0 for the finger means that none was down.
#pragma se target size=1x1
#pragma se input "turn.frag" frame=previous
uniform sampler2D before;

#include "../lib/pack.glsl"

const float REST = 150.0; // seconds for a turn while nobody touches it
const float START = 0.5; // 0..1, the turn it begins with

uniform int frame; // frames drawn since load
uniform float timeDelta; // seconds the frame before took
uniform vec2 mouse; // last touch, 0..1 of the screen
uniform int pointerCount; // fingers on the screen now, 0..10

void main(void) {
	vec4 was = texture2D(before, vec2(0.5));
	float turn = frame == 0 ? START : unpack(was.rg);
	float last = frame == 0 ? 0.0 : unpack(was.ba);

	float now = 0.0;
	if (pointerCount > 0) {
		vec2 p = mouse - 0.5;
		now = clamp(fract(atan(p.y, p.x + 1e-5) / 6.2831853), 0.001, 1.0);
	}
	if (now > 0.0 && last > 0.0) {
		// The shorter way round, so that passing 1 to 0 is a small step.
		turn += fract(now - last + 0.5) - 0.5;
	} else if (now == 0.0) {
		turn += min(timeDelta, 0.1) / REST;
	}
	gl_FragColor = vec4(pack(fract(turn)), pack(now));
}
