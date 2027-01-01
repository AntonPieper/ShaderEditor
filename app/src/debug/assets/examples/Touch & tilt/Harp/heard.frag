#version 300 es
precision highp float;

/// Listens: how much of each string's note is in what was heard last? One
/// pixel for each string. The sound is laid against a wave of that pitch;
/// what fits adds up, what does not cancels out, though a string of nearly the
/// same pitch hears a little of it. For your own voice instead,
/// write microphoneSamples for soundSamples here.

#pragma se pass size=12x1
uniform highp sampler2D soundSamples; // the last 2048 samples, the newest at the right

#include "harp.glsl"

uniform highp int soundRate; // samples a second
out vec4 loud;

void main() {
	float turn = 6.2831853 * pitch(int(gl_FragCoord.x)) * 4.0 / float(soundRate);
	vec2 sum = vec2(0.0);
	for (int i = 0; i < 512; ++i) { // for twelve pixels only
		vec2 ears = texelFetch(soundSamples, ivec2(4 * i, 0), 0).rg;
		float window = 0.5 - 0.5 * cos(6.2831853 * float(i) / 512.0);
		sum += window * (ears.r + ears.g) * vec2(cos(turn * float(i)), sin(turn * float(i)));
	}
	loud = vec4(sqrt(length(sum) / 60.0), 0.0, 0.0, 1.0);
}
