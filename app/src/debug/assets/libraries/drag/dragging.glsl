// The inside of a pass that remembers a drag, for a file of your own.
//
//   #pragma se pass size=6x1
//   #pragma se input self frame=previous
//   uniform sampler2D self;
// then the include of drag/dragging.glsl, and
//   void main() {
//     gl_FragColor = dragging(self, START, WAY, LOW, HIGH, 0.8);
//   }
// It has the uniforms it needs, and sets the precision: do not declare
// frame, timeDelta and touchEvents again in that file.
//
// MIT licence. Runs in GLSL ES 1.00 and 3.00, also where a fragment shader
// has no highp.

#ifndef LIB_DRAGGING_GLSL
#define LIB_DRAGGING_GLSL

// What is remembered needs all the digits there are, in read.glsl too.
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
precision highp int;
#endif

#include "read.glsl"

uniform int frame; // frames drawn since load
uniform float timeDelta; // seconds since the frame before
// What came since the last frame, the oldest first: x, y, 4 * finger + what (0 taken away,
// 1 comes, 2 is there or moves, 3 goes), seconds since the one before; -1 ends the list.
uniform vec4 touchEvents[32];

// The bytes that keep `v`, rounded to the nearest step.
vec3 dragBytes(float v) {
	v = clamp(v, -127.9, 127.9);
	float whole = floor(v), part = (v - whole) * 256.0;
	float g = floor(part), b = floor((part - g) * 256.0 + 0.5);
	if (b > 255.5) {
		b = 0.0;
		g += 1.0;
	}
	if (g > 255.5) {
		g = 0.0;
		whole += 1.0;
	}
	return vec3(whole + 128.0, g, b);
}

/// The pixel this pass draws: six in a row, `size=6x1`.
/// @param start the value before anybody drags
/// @param way how much a drag over the whole width and height changes it;
///   below 0 turns it round
/// @param low the least it can be; -100 for no limit
/// @param high the most it can be; 100 for no limit: from there it goes on at
///   -100, which nobody sees of an angle in whole turns
/// @param coast seconds in which it slows down when let go; 0 stops at once
vec4 dragging(sampler2D self, vec2 start, vec2 way,
		vec2 low, vec2 high, float coast) {
	bool first = frame == 0;
	vec2 value = first ? start : dragged(self);
	vec2 last = vec2(dragNumber(self, 2.0), dragNumber(self, 3.0));
	vec2 speed = first ? vec2(0.0) : vec2(dragNumber(self, 4.0), dragNumber(self, 5.0));
	float dt = clamp(timeDelta, 0.001, 0.05);

	// One finger drags, the first that comes; alpha says which, counted from 1.
	// Each place it was at is taken in its turn, so the value keeps up with it
	// from the first. A place is rounded as it will be kept: no error adds up.
	float held = first ? 0.0 : floor((1.0 - DRAG_READ(self, vec2(0.5)).a) * 255.0 + 0.5);
	vec2 moved = vec2(0.0);
	bool same = true; // not once the system took it away: nobody threw it
	for (int i = 0; i < 32; ++i) {
		vec4 t = touchEvents[i];
		if (t.w < 0.0) { break; }
		float finger = floor(t.z / 4.0) + 1.0, what = t.z - 4.0 * finger + 4.0;
		vec2 now = t.xy / vec2(6.0, 1.0); // the size of this pass
		now = vec2(dragValue(dragBytes(now.x)), dragValue(dragBytes(now.y)));
		if (what > 0.5 && what < 2.5 && (held == 0.0 || (held == finger && what < 1.5))) {
			held = finger;
			last = now;
			speed = vec2(0.0);
			same = true;
		}
		if (held != finger) { continue; }
		if (what > 0.5) {
			moved += way * (now - last);
			last = now;
		} else {
			same = false;
			speed = vec2(0.0);
		}
		if (what < 0.5 || what > 2.5) { held = 0.0; }
	}
	if (held > 0.0 || moved != vec2(0.0)) {
		value += moved;
		speed = same ? mix(moved / dt, speed, exp(-dt / 0.047)) : vec2(0.0);
	} else if (coast > 0.0) {
		vec2 slower = speed * exp(-dt / coast);
		value += coast * (speed - slower); // the way it goes meanwhile
		speed = slower * step(0.004 * abs(way), abs(slower)); // and it rests
	} else {
		speed = vec2(0.0);
	}
	value += 200.0 * (step(low, vec2(-100.0)) * step(value, vec2(-100.0))
		- step(100.0, high) * step(100.0, value));
	speed *= step(low, value) * step(value, high);
	value = clamp(value, low, high);

	float i = floor(gl_FragCoord.x);
	vec2 pair = i < 2.0 ? value : i < 4.0 ? last : speed;
	float n = mod(i, 2.0) < 0.5 ? pair.x : pair.y;
	return vec4(dragBytes(n), 255.0 - held) / 255.0;
}

#endif
