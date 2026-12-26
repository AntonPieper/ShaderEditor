// The fingers on the screen, each with its place, speed, taps and swipes.
//
// Include this file and ask: `Finger f = finger(0);`, the fingers are 0 to 9.
//   gl_FragColor = vec4(distance(gl_FragCoord.xy / resolution, finger(0).at));
// The pass touch.frag comes along and remembers them. Read it for the rules:
// a tap is a short touch that stayed, a swipe one that went far and fast.
//
// MIT licence. Needs `#version 300 es`.
#ifndef LIB_TOUCH_GLSL
#define LIB_TOUCH_GLSL

#if __VERSION__ < 300
#error touch/touch.glsl needs GLSL ES 3.00, say 300 es on the first line
#endif
#pragma se input "touch.frag"
uniform highp usampler2D touchState;

struct Finger {
	vec2 at, before, from; // now, a frame ago, where it came down; in shares of the picture, 0 to 1
	vec2 speed; // shares a second; stays as it was when the finger went
	bool comes, down, goes;
	uint came, taps, swipes; // how often until now
};
Finger finger(int i) {
	highp vec4 a = uintBitsToFloat(texelFetch(touchState, ivec2(i, 0), 0)), b = uintBitsToFloat(texelFetch(touchState, ivec2(i, 1), 0));
	uvec4 n = texelFetch(touchState, ivec2(i, 2), 0);
	return Finger(a.xy, uintBitsToFloat(texelFetch(touchState, ivec2(i, 3), 0).xy), a.zw, b.xy, b.w == 1.0, b.w == 1.0 || b.w == 2.0, b.w == 3.0, n.x, n.y, n.z);
}
#endif
