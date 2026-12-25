// Words and numbers from a text file, drawn with the phone's font, sharp at
// any size. Say these two lines above the include:
//   #pragma se input "words.txt" filter=linear
//   uniform sampler2D words;
// A line of the file is a word: line 0 is the first. A place is measured
// from the word's left bottom corner in heights of a line:
//   float ink = word(2, (gl_FragCoord.xy - corner) / size);
// Needs #version 300 es and a fragment shader (it uses fwidth).

#ifndef LIB_WORDS_GLSL
#define LIB_WORDS_GLSL

// The app draws each line 64 pixels high, the distance to the edges of its
// letters up to 8 pixels, and a table of where the lines are in the first
// pixel rows: texel 0 the number of lines and the width of a digit, then two
// a line, the left end and bottom of its text, then its length. The digits
// and the minus sign are one more line.
ivec2 wordTexel(int i) {
	vec4 c = floor(texelFetch(words, ivec2(i % textureSize(words, 0).x, i / textureSize(words, 0).x), 0) * 255.0 + 0.5);
	return ivec2(c.r * 256.0 + c.g, c.b * 256.0 + c.a);
}

int wordLines() {
	return wordTexel(0).x;
}

// Ink at `at` pixels from the left bottom of entry `i`; `px` of them make a pixel of the screen.
float entryInk(int i, vec2 at, float px) {
	vec2 from = vec2(wordTexel(1 + 2 * i));
	at = from + vec2(at.x, clamp(at.y, 0.5, 63.5));
	float far = (textureLod(words, at / vec2(textureSize(words, 0)), 0.0).r - 0.5) * 16.0;
	return clamp(far / max(px, 0.001) + 0.5, 0.0, 1.0);
}

/// How long a line of the file is, in heights of a line.
float wordWidth(int line) {
	return line >= 0 && line < wordLines() ? float(wordTexel(2 + 2 * line).x) / 64.0 : 0.0;
}

/// How much ink line `line` of the file has at `place`, 0 to 1.
float word(int line, vec2 place) {
	float px = fwidth(place.y) * 64.0;
	float wide = wordWidth(line);
	// No early return: a driver may then work fwidth out only for some of the
	// pixels side by side, and lines show at the ends of the word.
	bool here = wide > 0.0 && place.x > -0.1 && place.x < wide + 0.1 && place.y >= 0.0 && place.y < 1.0;
	return float(here) * entryInk(max(line, 0), place * 64.0, px);
}

// Glyphs of a number, the minus sign included.
int numberLength(int value) {
	int n = value < 0 ? 2 : 1;
	for (int rest = value / 10; rest != 0; rest /= 10) ++n;
	return n;
}

/// How long a number is, in heights of a line.
float numberWidth(int value) {
	return float(numberLength(value) * (wordTexel(0).y - 16)) / 64.0;
}

/// How much ink the number has at `place`, 0 to 1.
float number(int value, vec2 place) {
	float px = fwidth(place.y) * 64.0;
	float advance = float(wordTexel(0).y - 16);
	float x = place.x * 64.0;
	int length = numberLength(value);
	int at = clamp(int(floor(x / advance)), 0, length - 1);
	bool here = x >= 0.0 && x < float(length) * advance && place.y >= 0.0 && place.y < 1.0;
	int glyph = 10;
	if (value >= 0 || at > 0) {
		int rest = value;
		for (int i = at + 1; i < length; ++i) rest /= 10;
		glyph = abs(rest - rest / 10 * 10);
	}
	vec2 pixels = vec2(float(glyph) * (advance + 16.0) + x - float(at) * advance, place.y * 64.0);
	return float(here) * entryInk(wordLines(), pixels, px);
}

#endif
