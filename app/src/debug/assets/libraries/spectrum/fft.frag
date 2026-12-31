#version 300 es
precision highp float;
precision highp int;

/// The microphone's sound taken apart into its tones, for notes.frag.
/// fft-playback.frag is the same for what the phone plays, fft-sound.frag
/// for what the shader itself plays.

#pragma se pass size=2048x1 steps=3
#pragma se output format=rgba16f
uniform highp sampler2D microphoneSamples;
#pragma se input self
uniform highp sampler2D before;
#include <fft/fft.glsl>
#include "tones.glsl"

uniform int frame;
out vec4 color;

vec4 fftInput(ivec2 at) {
	return windowed(microphoneSamples, at.x);
}

void main() {
	color = fft(before, ivec2(gl_FragCoord.xy), ivec2(FFT_SIZE, 1), frame % 3, -1.0);
}
