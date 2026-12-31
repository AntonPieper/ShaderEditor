// The notes and the beat of what the phone plays, any app's music. As
// spectrum.glsl, which says more, but the microphone stays closed. Android
// asks for the microphone all the same: it has one permission for both.
//
// From the examples of ShaderEditor, MIT licence. Runs in GLSL ES 1.00 and
// 3.00, on a phone with OpenGL ES 3.0, which its passes need.

#ifndef LIB_SPECTRUM_PLAYBACK_GLSL
#define LIB_SPECTRUM_PLAYBACK_GLSL

#include "tones.glsl"

#pragma se input "notes-playback.frag" filter=linear
uniform highp sampler2D spectrumPlaybackNotes;
#pragma se input "beat-playback.frag"
uniform highp sampler2D spectrumPlaybackBeat;

/// As noteAt() of spectrum.glsl. r: how loud the tone at `x` is now, g: the
/// same falling slowly, b: how much louder than a frame ago.
vec4 playbackNoteAt(float x) {
	return SPECTRUM_READ(spectrumPlaybackNotes, vec2(x, 0.5));
}

/// As beatNow() of spectrum.glsl. r: how loud it all is, g: 1 on a beat and
/// then falling, b: the loudest note of late, a: grows by 1 on each beat.
vec4 playbackBeatNow() {
	return SPECTRUM_READ(spectrumPlaybackBeat, vec2(0.25, 0.5));
}

#endif
