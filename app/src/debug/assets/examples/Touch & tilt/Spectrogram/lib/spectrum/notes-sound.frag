#version 300 es
precision highp float;
precision highp int;

/// Of what the shader itself plays: the tones in the order of a piano, 9 octaves from left to right.
/// r: how loud now, g: falling slowly, b: how much louder than a frame ago.

#pragma se pass size=540x1
#pragma se output format=rgba16f
#pragma se input "fft-sound.frag"
uniform highp sampler2D fft;
#pragma se input self frame=previous
uniform highp sampler2D before;
#include "spectrum.glsl"

uniform int soundRate;
uniform float timeDelta;
out vec4 color;

void main() {
	color = note(fft, before, gl_FragCoord.x, 540.0, soundRate, timeDelta);
}
