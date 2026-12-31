// How loud each tone of a sound is, and when it beats. Draw noteAt(x).g, the
// loudness from low (x = 0) to high (x = 1). It listens to the microphone, for
// which Android asks; playback.glsl is the same for what the phone plays, and
// sound.glsl for the shader's own sound.
//
// You need no theory: the passes notes.frag and beat.frag come along with the
// include and listen. The smallest use, bars of the notes:
//     vec2 uv = gl_FragCoord.xy / resolution;
//     gl_FragColor = vec4(vec3(step(uv.y, noteAt(uv.x).g)), 1.0);
// Loud is 0..1 for -100..0 decibels: 0 is no sound at all, the notes of a
// quiet room lie around 0.2, those of music between 0.5 and 0.9.
//
// Each source has a file of its own, and a shader may include all three:
//     spectrum.glsl  the microphone          noteAt()          beatNow()
//     playback.glsl  what the phone plays    playbackNoteAt()  playbackBeatNow()
//     sound.glsl     the shader's own sound  soundNoteAt()     soundBeatNow()
// Only what you include is opened. For one of the passes alone see tones.glsl.
//
// From the examples of ShaderEditor, MIT licence. Runs in GLSL ES 1.00 and
// 3.00, on a phone with OpenGL ES 3.0, which its passes need.

#ifndef LIB_SPECTRUM_GLSL
#define LIB_SPECTRUM_GLSL

#include "tones.glsl"

#pragma se input "notes.frag" filter=linear
uniform highp sampler2D spectrumNotes;
#pragma se input "beat.frag"
uniform highp sampler2D spectrumBeat;

/// The tone of the microphone at `x`, 0..1 over 9 octaves, as on a piano.
/// r: how loud it is now, g: the same falling slowly, b: how much louder than
/// a frame ago.
vec4 noteAt(float x) {
	return SPECTRUM_READ(spectrumNotes, vec2(x, 0.5));
}

/// The beat of the microphone. r: how loud it all is, g: 1 on a beat and then
/// falling, b: the loudest note of late, a: a number that grows by 1 on each
/// beat.
vec4 beatNow() {
	return SPECTRUM_READ(spectrumBeat, vec2(0.25, 0.5));
}

#endif
