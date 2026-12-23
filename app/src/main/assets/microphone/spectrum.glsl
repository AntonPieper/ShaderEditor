// Sound as notes, for a pass of its own of 512x1: too much work for each
// pixel of a picture. From left to right 9 octaves:
//     hertz = 27.5 * exp2(9.0 * x), decibels = 100.0 * value - 100.0
uniform highp sampler2D backbuffer; // this pass before, for the slow fall
uniform highp float timeDelta;
uniform highp int soundRate; // samples a second
#if __VERSION__ >= 300
#define SOUND_READ texture
#else
#define SOUND_READ texture2D
#endif

highp float sampleAt(highp sampler2D sound, highp float ago) {
	return dot(SOUND_READ(sound, vec2(1.0 - (ago + 0.5) / 2048.0, 0.5)).rg, vec2(0.5));
}

// How strong a tone is in the newest samples, 1.0 for a full sine. More
// samples tell closer tones apart, fewer follow the sound faster.
highp float toneIn(highp sampler2D sound, highp float hertz, highp float samples) {
	highp float turn = hertz / float(soundRate), mean = 0.0;
	highp vec2 sum = vec2(0.0), still = vec2(0.0);
	// Four at a time: a GPU waits for the reads of one turn together.
	for (int i = 0; i < 512; ++i) {
		highp vec4 n = 4.0 * float(i) + vec4(0.0, 1.0, 2.0, 3.0);
		if (n.x >= samples) break;
		// Fades in and out (Blackman), or a tone would smear over all notes.
		highp vec4 c = cos(6.2831853 / samples * n), fade = 0.34 + c * (0.16 * c - 0.5);
		highp vec4 a = 6.2831853 * fract(turn * n), x = fade * cos(a), y = fade * sin(a);
		highp vec4 s = vec4(sampleAt(sound, n.x), sampleAt(sound, n.y), sampleAt(sound, n.z), sampleAt(sound, n.w));
		sum += vec2(dot(s, x), dot(s, y));
		still += vec2(dot(x, vec4(1.0)), dot(y, vec4(1.0)));
		mean += dot(s, vec4(1.0));
	}
	return length(sum - still * mean / samples) / (0.21 * samples);
}

// .r how loud each note is now; .g rises at once and falls 60 dB a second.
highp vec4 spectrum(highp sampler2D sound) {
	highp float x = gl_FragCoord.x / 512.0, hertz = 27.5 * exp2(9.0 * x);
	// As many samples as tell this pixel's note from the next.
	highp float samples = 4.0 * floor(min(512.0, float(soundRate) / (0.04872 * hertz)));
	highp float now = clamp(1.0 + 0.0868589 * log(max(toneIn(sound, hertz, samples), 1e-6)), 0.0, 1.0);
	return vec4(now, max(now, SOUND_READ(backbuffer, vec2(x, 0.5)).g - 0.6 * timeDelta), 0.0, 1.0);
}
