#version 300 es
precision highp float;
precision highp int;

/// The sound. Each pixel is one sample, red for the left ear and green for
/// the right, 256 at a time. Blue and alpha are not heard, so they can
/// remember. Pixel 0 to 11: how hard each string swings, and how hard it did
/// a block ago. The ten after them: where each finger was; and one more: how
/// many there were.

#pragma se input self frame=previous
uniform highp sampler2D before;

#include <noise/noise.glsl>
#include "harp.glsl"

uniform int soundPosition; // the number of the first sample here
uniform int soundRate; // samples a second
uniform vec2 resolution; // 256, 1
uniform int pointerCount; // fingers on the screen, 0..10
uniform vec3 pointers[10]; // where they are, in pixels of this block
out vec4 color;

#pragma se control "Ringing" min=0.25 max=3
const float RINGING = 1.0; // how long a string is heard
#pragma se control "Brightness of tone" min=0 max=2
const float BRIGHT = 1.0; // 0 is soft, 2 is sharp

// In steps the picture keeps exactly, so that a finger that rests on a
// string is never taken for one that crosses it.
float finger(int i) {
	return floor(pointers[i].x / resolution.x * 1024.0) / 1024.0;
}

float remembered(int pixel) {
	return texelFetch(before, ivec2(pixel, 0), 0).b;
}

// How hard string i is plucked in this block, 0 for not at all.
float pluck(int i) {
	float hard = 0.0, x = place(i);
	// Where a finger comes or goes, the others get new numbers: then none
	// of them has been pulled, but one may have been put on the string.
	int fingers = int(remembered(STRINGS + 10));
	bool same = pointerCount == fingers;
	bool on = false, wasOn = false;
	for (int f = 0; f < 10; ++f) {
		float now = finger(f), was = remembered(STRINGS + f);
		on = on || f < pointerCount && abs(now - x) < 0.03;
		wasOn = wasOn || f < fingers && abs(was - x) < 0.03;
		if (same && f < pointerCount && (was - x) * (now - x) < 0.0) {
			hard = max(hard, clamp(0.35 + 8.0 * abs(now - was), 0.0, 1.0));
		}
	}
	if (!same && on && !wasOn) {
		hard = 0.6;
	}
	// With no hand near, the wind plays: a note now and then.
	int beat = soundPosition / (soundRate / 3);
	if (pointerCount == 0 && beat != (soundPosition - 256) / (soundRate / 3)) {
		float wind = hash21(vec2(float(beat % 4096), 5.0));
		hard = max(hard, 0.35 * step(abs(20.0 * wind - float(i)), 0.5));
	}
	return hard;
}

void main() {
	int pixel = int(gl_FragCoord.x);
	color = vec4(0.0);
	for (int i = 0; i < STRINGS; ++i) {
		// How far the string has swung, 1 is once to and fro. In whole
		// numbers, which run over without losing a digit: a float would
		// hiss after a minute.
		uint speed = uint(pitch(i) / float(soundRate) * 4294967296.0);
		uint turns = uint(soundPosition + pixel) * speed;
		vec4 swung = 6.2831853 / 4294967296.0 * vec4(turns, turns * 2u, turns * 3u, turns * 4u);

		// A string swings as a whole, in halves, in thirds and in
		// quarters. The harder, the more of those: that is its twang.
		vec2 swing = texelFetch(before, ivec2(i, 0), 0).ab;
		swing.x = 1.0 - swing.x; // alpha starts as 1, and that is silence
		float a = mix(swing.x, swing.y, gl_FragCoord.x / 256.0);
		float tone = dot(sin(swung), a * vec4(1.0, 0.5 * a * BRIGHT, 0.4 * a * a * BRIGHT, 0.3 * a * a * a * BRIGHT));
		float right = place(i);
		color.rg += 0.30 * tone * vec2(1.0 - 0.6 * right, 0.4 + 0.6 * right);
	}
	color.rg /= 1.0 + abs(color.rg); // many strings at once stay below 1

	// Remember, for the next block.
	int f = pixel - STRINGS;
	if (f < 0) { // high strings die away sooner
		float was = remembered(pixel);
		float still = was * exp(-256.0 / float(soundRate) * (0.7 + 0.13 * float(pixel)) / RINGING);
		color.ba = vec2(max(still, pluck(pixel)), 1.0 - was);
	} else if (f < 10) {
		color.b = f < pointerCount ? finger(f) : 0.0;
	} else if (f == 10) {
		color.b = float(pointerCount);
	}
}
