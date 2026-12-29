// How loud each tone of a sound is, and when it beats. To see it, tick
// notes.frag too and draw texture2D(notes, vec2(x, 0.5)).g, the loudness from
// low (x = 0) to high (x = 1). With #version 300 es it is texture(...), and
// the functions of this file work only there.
//
// You need no theory: a pass of this library listens, and your shader reads
// a row of pixels. Read what you need:
// - notes.frag, 540x1: from left to right 9 octaves, as on a piano.
//   .r how loud that tone is now, .g the same falling slowly, .b how much
//   louder than a frame ago.
// - beat.frag, pixel 0 of 2x1: .r how loud, .g 1 on a beat and then falling,
//   .b the loudest note of late, .a a number that grows by 1 on each beat.
// Loud is 0..1 for -100..0 decibels: 0 is no sound at all, the notes of a
// quiet room lie around 0.2, those of music between 0.5 and 0.9.
//
// It listens to the microphone, or to what the phone plays, any app's music:
// choose in Adjust, "Listen to", or write LISTEN_TO in fft.frag. Only the
// one chosen is opened. For both Android asks for the microphone.
//
// The smallest use, bars of the notes:
//     #version 300 es
//     precision highp float;
//     #pragma se input "lib/spectrum/notes.frag" filter=linear
//     uniform highp sampler2D notes;
//     uniform vec2 resolution;
//     out vec4 color;
//     void main() {
//         vec2 uv = gl_FragCoord.xy / resolution;
//         color = vec4(step(uv.y, texture(notes, vec2(uv.x, 0.5)).g));
//     }
//
// For the sound the shader itself plays, read notes-sound.frag instead.
// Needs OpenGL ES 3.0 (#version 300 es) in the passes of the library; your
// own shader may be #version 100. The transform itself is the library fft,
// which takes anything; only the fft passes need it.
//
// From the examples of ShaderEditor, MIT licence.
// Pure functions only: no uniforms. For #version 300 es, in highp.

#ifndef LIB_SPECTRUM_GLSL
#define LIB_SPECTRUM_GLSL

// An older shader builds with this in it, but has none of it.
#if __VERSION__ >= 300

const int FFT_SIZE = 2048; // samples, and pixels of fft.frag
const int FFT_LATER = 32; // samples between the two looks at a tone
const int FFT_SHORT = 512; // samples of the quick window
const float OCTAVES = 9.0; // of notes.frag, from the lowest A of a piano

// ---- For your picture ----

/// The tone at a place in notes.frag, 0..1 from left to right, in hertz.
float hertzAt(float x) {
	return 27.5 * exp2(OCTAVES * x);
}

/// Where a tone is in notes.frag, 0..1. An octave is 1.0 / OCTAVES.
float placeOf(float hertz) {
	return log2(hertz / 27.5) / OCTAVES;
}

/// How strong to draw a note: 1 as loud as the loudest of late, 0 when
/// `range` decibels below it. So a quiet room fills the picture too, and
/// only no sound at all, as without the microphone, stays dark.
/// @param note from notes.frag
/// @param beat the pixel of beat.frag
float shown(float note, vec4 beat, float range) {
	return note > 0.0
		? clamp(1.0 + (note - beat.b) * 100.0 / range, 0.0, 1.0) : 0.0;
}

// ---- For the passes ----

/// 0..1 for -100..0 decibels; an amplitude of 1 is a full sine.
float loudness(float amplitude) {
	return clamp(1.0 + 0.2 * log2(max(amplitude, 1e-6)) / log2(10.0), 0.0, 1.0);
}

// a times b, both complex: b turns a.
vec2 turned(vec2 a, vec2 b) {
	return vec2(a.x * b.x - a.y * b.y, a.x * b.y + a.y * b.x);
}

float sampleOf(sampler2D sound, int n) {
	return dot(texelFetch(sound, ivec2(clamp(n, 0, FFT_SIZE - 1), 0), 0).rg, vec2(0.5));
}

float fade(int n, int size) { // Hann: 1 in the middle, 2 / size in all
	float x = float(n) / float(size);
	return n < 0 || n >= size ? 0.0 : 2.0 * (1.0 - cos(6.2831853 * x)) / float(size);
}

/// What fft.frag transforms, four waves in one pixel: the sound, and the
/// sound FFT_LATER samples before, both in a long window and in a quick one.
vec4 windowed(sampler2D sound, int n) {
	int all = FFT_SIZE - FFT_LATER, late = FFT_SIZE - FFT_SHORT;
	vec2 s = vec2(sampleOf(sound, n), sampleOf(sound, n - FFT_LATER));
	return vec4(s * fade(n - FFT_LATER, all), s * fade(n - late, FFT_SHORT));
}

// The tone in one place of the transform: how strong, and where it really is.
// A tone between two places turns further in FFT_LATER samples than the place
// itself does; that tells its pitch far finer than the places stand apart.
vec2 toneIn(vec2 z, vec2 mirrored, float place) {
	vec2 now = 0.5 * vec2(z.x + mirrored.x, z.y - mirrored.y);
	vec2 then = 0.5 * vec2(z.y + mirrored.y, mirrored.x - z.x);
	float expected = 6.2831853 * place * float(FFT_LATER) / float(FFT_SIZE);
	vec2 went = turned(vec2(dot(now, then), now.y * then.x - now.x * then.y),
		vec2(cos(expected), -sin(expected)));
	float more = dot(went, went) > 0.0 ? atan(went.y, went.x) : 0.0;
	return vec2(length(now), place + more * float(FFT_SIZE / FFT_LATER) / 6.2831853);
}

/// How strong the strongest tone around `hertz` is, 1.0 for a full sine.
/// @param width how far to look to each side, in octaves
/// @param rate the uniform soundRate
float toneLevel(sampler2D fft, float hertz, float width, int rate) {
	float unit = float(FFT_SIZE) / float(rate);
	float place = hertz * unit, reach = place * (exp2(width) - 1.0);
	// Low tones need the long window, high ones may follow quickly.
	float quick = smoothstep(1000.0, 3000.0, hertz);
	float near = quick > 0.0 ? 5.0 : 2.0;
	int first = max(int(ceil(place - reach - near)), 1);
	int last = min(int(place + reach + near), FFT_SIZE / 2 - 1);
	vec2 most = vec2(0.0);
	for (int k = first; k <= last; ++k) {
		vec4 z = texelFetch(fft, ivec2(k, 0), 0);
		vec4 m = texelFetch(fft, ivec2(FFT_SIZE - k, 0), 0);
		vec2 slow = toneIn(z.xy, m.xy, float(k)), fast = toneIn(z.zw, m.zw, float(k));
		vec2 off = abs(vec2(slow.y, fast.y) - place) / reach;
		most = max(most, vec2(slow.x, fast.x) * smoothstep(3.0, 0.5, off));
	}
	return mix(most.x, most.y, quick);
}

/// The pixel `x` of notes.frag, `size` pixels wide. r: how loud the note is,
/// 0..1 for -100..0 decibels. g: the same, but falling only 60 decibels a
/// second. b: how much louder it is than a frame ago.
/// @param before this pass a frame ago
vec4 note(sampler2D fft, sampler2D before, float x, float size, int rate, float timeDelta) {
	float now = loudness(toneLevel(fft, hertzAt(x / size), 0.5 * OCTAVES / size, rate));
	vec4 was = texelFetch(before, ivec2(x, 0), 0);
	return vec4(now, max(now, was.g - 0.6 * timeDelta), max(now - was.r, 0.0), 1.0);
}

/// The pixel `x` of beat.frag, which has two. The first is for you: r how
/// loud it is, g 1 on a beat and then falling, b the loudest note of late,
/// a grows by 1 on each beat. The second is what it needs to remember.
vec4 beatOf(sampler2D notes, sampler2D before, int x, float timeDelta) {
	vec4 was = texelFetch(before, ivec2(0), 0), kept = texelFetch(before, ivec2(1, 0), 0);
	float most = 0.0, rise = 0.0;
	int n = textureSize(notes, 0).x;
	for (int i = 0; i < n; ++i) { // each of them: a whistle is only one
		vec4 a = texelFetch(notes, ivec2(i, 0), 0);
		most = max(most, a.r);
		if (a.r > max(was.b - 0.5, 0.2)) rise += a.b / float(n);
	}
	// The loudest of late falls 4 decibels a second. In one frame that is less
	// than a half float can hold, so it is saved up in kept.a.
	float fall = kept.a + 0.04 * timeDelta, due = step(0.004, fall);
	float peak = max(max(most, was.b - due * fall), 0.35);
	// A beat: more notes rise at once than of late, and none was just now.
	float since = kept.g + timeDelta;
	bool beat = rise > 0.006 + 2.2 * kept.r && rise > kept.b && since > 0.2;
	if (x == 1) {
		return vec4(mix(kept.r, rise, 1.0 - exp(-timeDelta / 0.8)), beat ? 0.0 : min(since, 9.0), rise, fall - due * fall);
	}
	return vec4(mix(was.r, most, 1.0 - exp(-timeDelta / 0.08)),
		beat ? 1.0 : was.g * exp(-timeDelta / 0.18), peak, mod(was.a + float(beat), 1024.0));
}

#endif
#endif
