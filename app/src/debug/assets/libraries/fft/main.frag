#version 300 es
precision highp float;
precision highp int;

/// The library's example: a picture blurred. It is taken apart into waves,
/// the short ones are weakened, and it is put back together. A wide blur
/// costs as much as a narrow one.
#pragma se pass size=256x256 steps=8
#pragma se output format=rgba16f
#pragma se input self
uniform highp sampler2D before;
#include "fft.glsl"

uniform highp int frame;
uniform float time;
out vec4 color;

const ivec2 SIZE = ivec2(256);

vec4 fftInput(ivec2 at) {
	// 4 runs there, 4 back. Both ways divide by the width, so that half
	// floats hold the numbers in between.
	if (frame % 8 < 4) {
		// The picture: a checked board in .r, a ring in .b.
		float board = float((at.x / 32 + at.y / 32) % 2);
		float ring = step(abs(distance(vec2(at), vec2(128.0)) - 70.0), 6.0);
		return vec4(board, 0.0, ring, 0.0) / float(SIZE.x);
	}
	// On the way back each wave is weakened, the shorter the more.
	vec2 f = vec2(at) / vec2(SIZE);
	f -= step(0.5, f);
	float blur = 6.0 - 6.0 * cos(time); // in pixels
	return texelFetch(before, at, 0) * exp(-19.739 * blur * blur * dot(f, f)) /
			float(SIZE.y);
}

void main() {
	int run = frame % 8;
	color = fft(before, ivec2(gl_FragCoord.xy), SIZE, run % 4,
			run < 4 ? -1.0 : 1.0);
	if (run == 7) {
		// The board grey, the ring warm: each channel was blurred apart.
		color = vec4(color.r + color.b, color.r + 0.6 * color.b, color.r, 1.0);
	}
}
