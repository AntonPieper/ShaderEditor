// The notes and the beat of the sound the shader itself plays, heard or
// silent. As spectrum.glsl, which says more. It needs a shader with a line
// #pragma se sound, and Android asks for nothing.
//
// From the examples of ShaderEditor, MIT licence. Runs in GLSL ES 1.00 and
// 3.00, on a phone with OpenGL ES 3.0, which its passes need.

#ifndef LIB_SPECTRUM_SOUND_GLSL
#define LIB_SPECTRUM_SOUND_GLSL

#include "tones.glsl"

#pragma se input "notes-sound.frag" filter=linear
uniform highp sampler2D spectrumSoundNotes;
#pragma se input "beat-sound.frag"
uniform highp sampler2D spectrumSoundBeat;

/// As noteAt() of spectrum.glsl. r: how loud the tone at `x` is now, g: the
/// same falling slowly, b: how much louder than a frame ago.
vec4 soundNoteAt(float x) {
	return SPECTRUM_READ(spectrumSoundNotes, vec2(x, 0.5));
}

/// As beatNow() of spectrum.glsl. r: how loud it all is, g: 1 on a beat and
/// then falling, b: the loudest note of late, a: grows by 1 on each beat.
vec4 soundBeatNow() {
	return SPECTRUM_READ(spectrumSoundBeat, vec2(0.25, 0.5));
}

#endif
