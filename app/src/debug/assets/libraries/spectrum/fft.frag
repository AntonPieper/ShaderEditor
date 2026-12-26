#version 300 es
precision highp float;
precision highp int;

/// The sound taken apart into its tones. notes.frag reads it.
/// fft-sound.frag is the same for what the shader itself plays.

#pragma se control choices="Microphone, What the phone plays"
const int LISTEN_TO = 0;
// A constant, so that the other one is not even opened.
const bool MICROPHONE = LISTEN_TO == 0;

#pragma se pass size=2048x1 steps=3
#pragma se output format=rgba16f
#pragma se input microphone
uniform highp sampler2D microphone;
#pragma se input playback
uniform highp sampler2D playback;
#pragma se input self
uniform highp sampler2D before;
#include <fft/fft.glsl>
#include "spectrum.glsl"

uniform int frame;
out vec4 color;

vec4 fftInput(ivec2 at) {
	return MICROPHONE ? windowed(microphone, at.x) : windowed(playback, at.x);
}

void main() {
	color = fft(before, ivec2(gl_FragCoord.xy), ivec2(FFT_SIZE, 1), frame % 3, -1.0);
}
