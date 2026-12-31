#version 300 es
precision highp float;
precision highp int;

/// What the phone plays taken apart into its tones, for notes-playback.frag;
/// else as fft.frag.

#pragma se pass size=2048x1 steps=3
#pragma se output format=rgba16f
uniform highp sampler2D playbackSamples;
#pragma se input self
uniform highp sampler2D before;
#include <fft/fft.glsl>
#include "tones.glsl"

uniform int frame;
out vec4 color;

vec4 fftInput(ivec2 at) {
	return windowed(playbackSamples, at.x);
}

void main() {
	color = fft(before, ivec2(gl_FragCoord.xy), ivec2(FFT_SIZE, 1), frame % 3, -1.0);
}
