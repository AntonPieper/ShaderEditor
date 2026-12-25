#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

/// Where the eye stands, moved by dragging: it stays where a drag left
/// it, and the next one goes on from there. Three pixels remember it:
/// 0: how far round and how high the eye is, both 0..1;
/// 1: where the finger was a frame ago, 0..1 of the screen; 0 for none;
/// 2: how many fingers there were.

#pragma se pass size=3x1
#pragma se input self frame=previous
uniform sampler2D before;

#include <pack/pack.glsl>

uniform int frame; // frames drawn since load
uniform vec2 mouse; // last touch, 0..1 of the screen
uniform int pointerCount; // fingers on the screen now, 0..10

vec2 remembered(float pixel) {
	vec4 c = texture2D(before, vec2((pixel + 0.5) / 3.0, 0.5));
	return vec2(unpack(c.rg), unpack(c.ba));
}

void main(void) {
	vec2 eye = frame == 0 ? vec2(0.5, 0.42) : remembered(0.0);
	vec2 last = frame == 0 ? vec2(0.0) : remembered(1.0);
	vec2 now = pointerCount > 0 ? clamp(mouse, 0.001, 1.0) : vec2(0.0);

	// Where a finger comes or goes, the first one may be another: it is
	// just put down, and has not moved.
	int fingers = int(255.0 * texture2D(before, vec2(2.5 / 3.0, 0.5)).r + 0.5);
	if (pointerCount != fingers) last = vec2(0.0);

	// Only a finger that was down before has moved by anything. Round
	// and round has no end, up and down has.
	if (last.x > 0.0 && now.x > 0.0) {
		eye += (last - now) * vec2(0.5, 0.8);
		eye = vec2(fract(eye.x), clamp(eye.y, 0.0, 1.0));
	}
	vec2 keep = gl_FragCoord.x < 1.0 ? eye : now;
	gl_FragColor = vec4(pack(keep.x), pack(keep.y));
	if (gl_FragCoord.x > 2.0) gl_FragColor.r = float(pointerCount) / 255.0;
}
