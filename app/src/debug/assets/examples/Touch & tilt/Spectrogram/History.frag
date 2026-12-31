#version 300 es
precision highp float;

/// The last seconds of all notes, for main.frag to read: a column every
/// sixtieth of a second. The columns are written round and round, so that
/// the past never has to be moved, only the place of "now".
/// r: how loud, g: the beat, b: grows to 1 in two seconds without any sound.

#pragma se pass size=512x540
#pragma se input self frame=previous
uniform sampler2D before;
// The microphone. Another source is another file and other names, here and in
// main.frag: <spectrum/playback.glsl> with playbackNoteAt() and
// playbackBeatNow() is what the phone plays, <spectrum/sound.glsl> with
// soundNoteAt() and soundBeatNow() what the shader itself plays.
#include <spectrum/spectrum.glsl>

#pragma se control min=20.0 max=90.0
const float RANGE = 55.0; // decibels from black to the brightest

uniform float time, timeDelta;
out vec4 color;

void main() {
	ivec2 at = ivec2(gl_FragCoord.xy);
	// The columns of the time since the last frame, so that no column stays
	// empty whatever the frame rate is; a bit more, as time is rounded.
	float head = floor(time * 60.0);
	float last = floor((time - timeDelta) * 60.0 - 0.05);
	if (mod(head - float(at.x), 512.0) < head - last) {
		float loud = noteAt(gl_FragCoord.y / 540.0).r;
		vec4 b = beatNow();
		// Half of it is the newest column so far: what holds stays bright,
		// what flickers for one frame, as noise does, is dimmed.
		vec4 was = texelFetch(before, ivec2(int(mod(last, 512.0)), at.y), 0);
		float silent = b.r < 0.02 ? was.b + (head - last) / 120.0 : 0.0;
		color = vec4(mix(was.r, shown(loud, b, RANGE), 0.5), b.g, silent, 1.0);
	} else {
		color = texelFetch(before, at, 0);
	}
}
