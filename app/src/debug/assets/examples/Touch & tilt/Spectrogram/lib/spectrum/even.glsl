// The tones of a sound in even steps of hertz, as analysers show them, where
// notes.frag has them as on a piano. It reads the pass fft.frag, or
// fft-playback.frag or fft-sound.frag. The smallest use, 512 bars:
//     #pragma se input "lib/spectrum/fft.frag"
//     uniform highp sampler2D fft;
//     float loud = loudness(evenLevel(fft, int(uv.x * 512.0)));
//
// From the examples of ShaderEditor, MIT licence.
// Pure functions only: no uniforms. In highp.

#ifndef LIB_SPECTRUM_EVEN_GLSL
#define LIB_SPECTRUM_EVEN_GLSL

#include "tones.glsl"

// An older shader builds with this in it, but has none of it.
#if __VERSION__ >= 300

vec2 evenTone(sampler2D fft, int k) {
	vec2 z = texelFetch(fft, ivec2(k & (FFT_SIZE - 1), 0), 0).xy;
	vec2 m = texelFetch(fft, ivec2(-k & (FFT_SIZE - 1), 0), 0).xy;
	return 0.5 * vec2(z.x + m.x, z.y - m.y);
}

/// How strong the tone of k * soundRate / 2048 hertz is, k from 0 to 1024;
/// 1.0 for a full sine. With its neighbours the Hann window of fft.frag
/// becomes a Blackman window, which keeps a loud tone out of those further
/// off.
float evenLevel(sampler2D fft, int k) {
	return length(0.17 * evenTone(fft, k) - 0.04 *
		(evenTone(fft, k - 1) + evenTone(fft, k + 1))) / 0.21;
}

#endif
#endif
