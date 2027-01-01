// The fingers on the screen, each with its place, speed, taps and swipes.
//
// Include this file and ask: `Finger f = finger(0);`, the fingers are 0 to 9.
// Dark where the first one is:
//   float far = distance(gl_FragCoord.xy / resolution, finger(0).at);
//   gl_FragColor = vec4(vec3(far), 1.0);
// The pass touch.frag comes along and remembers them. Read it for the rules:
// a tap is a short touch that stayed, a swipe one that went far and fast.
//
// MIT licence. Runs in GLSL ES 1.00 and 3.00.
#ifndef LIB_TOUCH_GLSL
#define LIB_TOUCH_GLSL
#pragma se input "touch.frag"
uniform highp sampler2D touchState;
#if __VERSION__ >= 300
#define TOUCH_READ texture
#else
#define TOUCH_READ texture2D
#endif

struct Finger {
	highp vec2 at, before, from; // now, a frame ago, where it came down; in shares of the picture, 0 to 1
	highp vec2 speed; // shares a second; stays as it was when the finger went
	bool comes, down, goes;
	int came, taps, swipes; // how often until now
};
highp vec4 touchAt(int i, int row) { return TOUCH_READ(touchState, (vec2(i, row) + 0.5) / vec2(10.0, 20.0)); }
// A number in three bytes, with 0 in the middle.
highp float touchNumber(int i, int row) { return dot(touchAt(i, row).rgb, vec3(16711680.0, 65280.0, 255.0)) - 8388608.0; }
highp vec2 touchPair(int i, int row) { return vec2(touchNumber(i, row), touchNumber(i, row + 1)) / 131072.0; }
highp int touchCount(int i, int row) { return int(dot(floor(touchAt(i, row).rgb * 255.0 + 0.5), vec3(65536.0, 256.0, 1.0)) - 8388608.0); }

/// Finger `i`, 0 to 9: a finger has the smallest number that is free when it comes.
Finger finger(int i) {
	float stands = floor(touchAt(i, 0).a * 255.0 - 0.5); // 1 comes, 2 is down, 3 goes
	return Finger(touchPair(i, 0), touchPair(i, 4), touchPair(i, 2), touchPair(i, 6),
		stands == 1.0, stands == 1.0 || stands == 2.0, stands == 3.0,
		touchCount(i, 10), touchCount(i, 11), touchCount(i, 12));
}

#define TOUCH_LIFTS // what follows is there, since version 4
// A finger that lifted, kept until the next with its number lifts.
struct Lift {
	highp vec2 from, at; // where it came down and where it lifted, as in Finger
	highp int order; // the first lift of all fingers is 1; 0: none yet
	bool now; // in this frame
};
/// The last lift of finger `i`, also where another has come since with its number.
Lift lastLift(int i) {
	return Lift(touchPair(i, 14), touchPair(i, 16), touchCount(i, 18), touchAt(i, 18).a * 255.0 > 1.5);
}
/// How many fingers have lifted. A pass drawn less often remembers it: a lift
/// whose `order` is above that is new to it.
highp int lifts() { return touchCount(0, 19); }
#endif
