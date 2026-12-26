#version 300 es
precision highp float;

/// The last seconds of all notes, for main.frag to read: a column every
/// sixtieth of a second. The columns are written round and round, so that
/// the past never has to be moved, only the place of "now".

#pragma se pass size=512x540
#pragma se input self frame=previous
uniform sampler2D before;
#pragma se input "lib/spectrum/notes.frag"
uniform highp sampler2D notes;
#pragma se input "lib/spectrum/beat.frag"
uniform highp sampler2D beat;
#include <spectrum/spectrum.glsl>

#pragma se control min=20.0 max=90.0
const float RANGE = 55.0; // decibels from black to the brightest

uniform float time, timeDelta;
out vec4 color;

void main() {
	ivec2 at = ivec2(gl_FragCoord.xy);
	// The columns of the time since the last frame, so that no column stays
	// empty whatever the frame rate is.
	float head = floor(time * 60.0), last = floor((time - timeDelta) * 60.0);
	if (mod(head - float(at.x), 512.0) < head - last) {
		float loud = texelFetch(notes, ivec2(at.y, 0), 0).r;
		vec4 b = texelFetch(beat, ivec2(0), 0);
		// Half of it is the column before: what holds stays bright, what
		// flickers for one frame, as noise does, is dimmed.
		float was = texelFetch(before, ivec2((at.x + 511) % 512, at.y), 0).r;
		color = vec4(mix(was, shown(loud, b, RANGE), 0.5), b.g, 0.0, 1.0);
	} else {
		color = texelFetch(before, at, 0);
	}
}
