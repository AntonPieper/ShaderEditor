// The inside of a pass that remembers where one looks, for a file of your own.
//
//   #pragma se pass size=14x1
//   #pragma se input self frame=previous
//   uniform sampler2D self;
// then the include of look/looking.glsl, and
//   void main() {
//     gl_FragColor = looking(self, MIDDLE, ZOOM, FARTHEST, NEAREST);
//   }
// Places count from the middle of the screen, 1 is its shorter side.
// The shader reads it with look/read.glsl and an input line of its own. It has
// the uniforms it needs, and sets the precision: do not declare resolution,
// pictureResolution and touchEvents again in that file.
//
// Every place a finger was at is taken in its turn, from its first, so the
// picture lies still under it. What lay there when it came is kept and the
// middle reckoned from that, so no error adds up.
//
// MIT licence. Runs in GLSL ES 1.00 and 3.00.

#ifndef LIB_LOOKING_GLSL
#define LIB_LOOKING_GLSL

// What is remembered needs all the digits there are.
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
precision highp int;
#endif

#include "read.glsl"

uniform vec2 resolution;
uniform vec2 pictureResolution; // the size of the whole picture
// What came since the last frame, the oldest first: x, y, 4 * finger + what (0 taken away,
// 1 comes, 2 is there or moves, 3 goes), seconds since the one before; -1 ends the list.
uniform vec4 touchEvents[32];

// The four bytes that keep `v`.
vec4 lookKept(float v) {
	v = clamp(v, -127.9, 127.9);
	// From 0.5 on a float is a whole number of steps. Below, a half goes to the even
	// one: always up, the picture would creep.
	if (abs(v) < 0.5) {
		float n = floor(v * 16777216.0 + 0.5);
		if (n - v * 16777216.0 == 0.5) { n -= mod(n, 2.0); }
		v = n / 16777216.0;
	}
	float r = floor(v), g = (v - r) * 256.0, b = fract(g) * 256.0;
	return vec4(r + 128.0, floor(g), floor(b), fract(b) * 256.0);
}

// The middle of the fingers that are down, of one or of two.
vec2 lookMiddle(vec4 at, vec2 who) {
	return who.y == 0.0 ? at.xy : who.x == 0.0 ? at.zw : 0.5 * (at.xy + at.zw);
}

// How far two fingers are apart.
float lookApart(vec4 at) {
	return max(length(at.xy - at.zw), 0.02);
}

/// The pixel this pass draws: fourteen in a row, `size=14x1`.
/// @param middle the place in the middle of the screen before anybody moves it
/// @param zoom how large the picture is then; 1 fills the screen
/// @param farthest the least it can be, above 0.01
/// @param nearest the most it can be; it moves in steps of a pixel where this
///   times the way from the start is some 10000, as 64 times at a place 150 off
vec4 looking(highp sampler2D self, vec2 middle, float zoom, float farthest, float nearest) {
	// Which fingers are followed, counted from 1, 0 for none; for how many
	// frames none said anything; and 1, which no new picture has, black or clear.
	vec4 who = lookBytes(self, 13.0);
	float wide = 1.0 / zoom, frame = 1.0 / 60.0; // how much is seen; how long a frame takes
	vec2 held = vec2(0.0), speed = vec2(0.0); // the place under the fingers; shorter sides of the screen a second
	vec4 at = vec4(0.0); // where the two fingers are
	float alone = 1.0; // for how many seconds no second one was down
	vec2 shape = pictureResolution / min(pictureResolution.x, pictureResolution.y);
	if (who.a == 1.0) {
		middle = lookPair(self, 0.0);
		wide = lookNumber(self, 2.0);
		held = lookPair(self, 3.0);
		at = vec4(lookPair(self, 5.0), lookPair(self, 7.0));
		speed = lookPair(self, 9.0);
		frame = lookNumber(self, 11.0);
		alone = lookNumber(self, 12.0);
	}
	float quiet = min(who.z + 1.0, 5.0), spent = 0.0;
	bool said = false;
	for (int i = 0; i < 32; ++i) {
		vec4 t = touchEvents[i];
		if (t.w < 0.0) { break; }
		said = true;
		spent += t.w;
		float finger = floor(t.z / 4.0) + 1.0, what = t.z - 4.0 * finger + 4.0;
		vec2 p = (t.xy / resolution - 0.5) * shape;
		bool first = who.x == finger, second = who.y == finger, known = first || second;
		if (!known) {
			// A third waits until one of the two has gone.
			first = who.x == 0.0;
			second = !first && who.y == 0.0;
			if (!(first || second) || what < 0.5 || what > 2.5) { continue; }
		}
		vec4 before = at;
		alone = who.x * who.y > 0.0 ? 0.0 : min(alone + t.w, 1.0);
		if (what > 0.5) { at = first ? vec4(p, at.zw) : vec4(at.xy, p); }
		bool comes = !known || (what > 0.5 && what < 1.5), goes = what < 0.5 || what > 2.5;
		if (!comes && what > 0.5) {
			if (who.x > 0.0 && who.y > 0.0) {
				wide = clamp(wide * lookApart(before) / lookApart(at), 1.0 / nearest, 1.0 / farthest);
			} else if (!goes) {
				// The speed of the last tenth of a second.
				vec4 way = at - before;
				speed = mix(speed, (way.xy + way.zw) / max(t.w, 1.0e-3), 1.0 - exp(-t.w / 0.03));
			} else if (t.w > 0.1 || length(speed) < 0.15 || alone < 0.15) {
				// It lay still, or is what is left of two that do not lift at once.
				speed = vec2(0.0);
			}
			middle = held - lookMiddle(at, who.xy) * wide;
		}
		if (comes || goes) {
			// Others hold it now, and nothing may move by that.
			bool thrown = what > 2.5 && who.x * who.y == 0.0;
			float now = goes ? 0.0 : finger;
			who.xy = first ? vec2(now, who.y) : vec2(who.x, now);
			speed = thrown ? speed : vec2(0.0);
			held = middle + lookMiddle(at, who.xy) * wide;
		}
	}
	if (said) {
		// The list says how long a frame takes: a file that reads timeDelta never rests.
		if (quiet < 5.0) { frame = mix(frame, clamp(spent / quiet, 0.004, 0.05), 0.2); }
		quiet = 0.0;
	} else if (who.x + who.y == 0.0) {
		float slower = exp(-frame / 0.35);
		middle -= 0.35 * speed * (1.0 - slower) * wide;
		speed *= length(speed) < 0.01 ? 0.0 : slower; // and it rests
	}
	middle = clamp(middle, -100.0, 100.0);

	float i = floor(gl_FragCoord.x);
	if (i > 12.5) { return vec4(who.xy, quiet, 1.0) / 255.0; }
	vec2 pair = i < 2.0 ? middle : i < 3.0 ? vec2(wide) : i < 5.0 ? held.yx : i < 7.0 ? at.yx
		: i < 9.0 ? at.wz : i < 11.0 ? speed.yx : vec2(alone, frame);
	return lookKept(mod(i, 2.0) < 0.5 ? pair.x : pair.y) / 255.0;
}

#endif
