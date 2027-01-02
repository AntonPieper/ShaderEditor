// Takes a row of numbers or a picture apart into waves, and puts it back
// together. Change the waves in between, and a wide blur costs as much as
// a narrow one. It needs #version 300 es in the first line of your shader.
// What to transform you write in fftInput; a pass with `steps` runs fft.
//
// This is the fast Fourier transform; you need not know how it works.
// What goes in: one function you write, fftInput(at), the numbers at a pixel.
// What comes out, after all runs of a pass:
// - there (way -1.0): the pixel k holds the wave that repeats k times across.
//   Its strength is length(.rg); k beyond half the width is the wave
//   width - k the other way round. Nothing is scaled: a full wave of height 1
//   gives half the number of pixels.
// - back (way 1.0): the numbers again, times width * height.
// A pixel holds two pairs, .rg and .ba, transformed side by side. A blur
// that treats a wave and its mirror alike keeps all four channels apart.
// Width and height are each a power of two, 1 to 4096; a height of 1 is a
// row. The pass runs as often as fftSteps() of both sides says: 1 to 16
// pixels take 1 run, to 256 take 2, to 4096 take 3.
//
// The smallest use, the waves in what the microphone hears, .r and .g of
// the pixel k for the one that repeats k times in the 2048 samples:
//     #version 300 es
//     precision highp float;
//     #pragma se pass size=2048x1 steps=3
//     #pragma se output format=rgba16f
//     uniform highp sampler2D microphoneSamples;
//     #pragma se input self
//     uniform highp sampler2D before;
//     (here the line that includes fft/fft.glsl)
//     uniform highp int frame;
//     out vec4 color;
//     vec4 fftInput(ivec2 at) { return texelFetch(microphoneSamples, at, 0); }
//     void main() { color = fft(before, ivec2(gl_FragCoord.xy), ivec2(2048, 1), frame % 3, -1.0); }
//
// A picture there and back, blurred: main.frag of this library.
//
// From the examples of ShaderEditor, MIT licence.
// Pure functions only: no uniforms. For #version 300 es, in highp.

#ifndef LIB_FFT_GLSL
#define LIB_FFT_GLSL

// An older shader builds with this in it, but has none of it.
#if __VERSION__ >= 300

/// You write this one: what stands at a pixel before the transform.
vec4 fftInput(ivec2 at);

/// a times b, both complex.
vec2 complexMul(vec2 a, vec2 b) {
	return vec2(a.x * b.x - a.y * b.y, a.x * b.y + a.y * b.x);
}

/// How many runs a side of that many pixels takes; none for 1.
int fftSteps(int size) {
	return (int(log2(float(size)) + 0.5) + 3) / 4;
}

ivec2 fftPlace(ivec2 at, bool upwards, int n) {
	return upwards ? ivec2(at.x, n) : ivec2(n, at.y);
}

vec4 fftTurn(vec4 both, vec2 by) {
	return vec4(complexMul(both.xy, by), complexMul(both.zw, by));
}

/// One run of the transform, for the pixel `at`. The last run holds the
/// result, not scaled: there and back is width * height times as much.
/// @param before what the run before drew, `#pragma se input self`
/// @param size of the pass, each side a power of two, at most 4096
/// @param step 0 for the first run
/// @param way -1.0 there, 1.0 back
vec4 fft(sampler2D before, ivec2 at, ivec2 size, int step, float way) {
	// First along the rows, then along the columns.
	int across = fftSteps(size.x);
	bool upwards = step >= across;
	int count = upwards ? size.y : size.x, x = upwards ? at.y : at.x;
	int turn = upwards ? step - across : step;

	// Each run joins 16 shorter transforms to a longer one, the first run of
	// a side as many as are left over, 2 to 16.
	// No shifts here: Adreno has got them wrong where a condition chose how far.
	int runs = fftSteps(count), first = count / (runs == 3 ? 256 : runs == 2 ? 16 : 1);
	int join = turn == 0 ? first : 16;
	int whole = first * (turn == 2 ? 256 : turn == 1 ? 16 : 1), part = whole / join;
	int from = x / whole * part + x % part;
	float angle = way * 6.2831853 * float(x % whole) / float(whole);
	// The last first: w turns on all that came before, one turn a pixel. Two
	// loops, or a phone asks fftInput in every run and throws it away.
	vec2 w = vec2(cos(angle), sin(angle));
	vec4 sum = vec4(0.0);
	int apart = count / join;
	if (step == 0) {
		for (int i = join - 1; i >= 0; --i) {
			sum = fftInput(fftPlace(at, upwards, from + i * apart)) + fftTurn(sum, w);
		}
	} else {
		for (int i = join - 1; i >= 0; --i) {
			sum = texelFetch(before, fftPlace(at, upwards, from + i * apart), 0) + fftTurn(sum, w);
		}
	}
	return sum;
}

#endif
#endif
