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

// The app draws rows of 64 pixels, a line 8 pixels from the left, and the
// distance to the edges of the letters up to 8 pixels.

// The lines of the file; one more row holds the digits and the minus sign.
int wordLines() {
	return textureSize(words, 0).y / 64 - 1;
}

float rowLength(int row) {
	vec2 c = texelFetch(words, ivec2(0, row * 64), 0).gb;
	return dot(floor(c * 255.0 + 0.5), vec2(256.0, 1.0));
}

// Ink at the texel `at` of a row; `px` texels make a pixel of the screen.
float rowInk(int row, vec2 at, float px) {
	at.y = float(row * 64) + clamp(at.y, 0.5, 63.5);
	float far = (textureLod(words, at / vec2(textureSize(words, 0)), 0.0).r - 0.5) * 16.0;
	return clamp(far / max(px, 0.001) + 0.5, 0.0, 1.0);
}

/// How long a line of the file is, in heights of a line.
float wordWidth(int line) {
	return line >= 0 && line < wordLines() ? rowLength(line) / 64.0 : 0.0;
}

/// How much ink line `line` of the file has at `place`, 0 to 1.
float word(int line, vec2 place) {
	float px = fwidth(place.y) * 64.0;
	float wide = wordWidth(line);
	if (place.x < -0.1 || place.x > wide + 0.1 || place.y < 0.0 || place.y >= 1.0
			|| wide <= 0.0) return 0.0;
	return rowInk(line, place * 64.0 + vec2(8.0, 0.0), px);
}

// Glyphs of a number, the minus sign included.
int numberLength(int value) {
	int n = value < 0 ? 2 : 1;
	for (int rest = value / 10; rest != 0; rest /= 10) ++n;
	return n;
}

/// How long a number is, in heights of a line.
float numberWidth(int value) {
	return float(numberLength(value)) * rowLength(wordLines()) / 64.0;
}

/// How much ink the number has at `place`, 0 to 1.
float number(int value, vec2 place) {
	float px = fwidth(place.y) * 64.0;
	float advance = rowLength(wordLines());
	float x = place.x * 64.0;
	int length = numberLength(value);
	int at = int(floor(x / advance));
	if (x < 0.0 || at >= length || place.y < 0.0 || place.y >= 1.0) return 0.0;
	int glyph = 10;
	if (value >= 0 || at > 0) {
		int rest = value;
		for (int i = at + 1; i < length; ++i) rest /= 10;
		glyph = abs(rest - rest / 10 * 10);
	}
	vec2 texel = vec2(float(glyph) * (advance + 16.0) + 8.0 + x - float(at) * advance,
			place.y * 64.0);
	return rowInk(wordLines(), texel, px);
}

#endif
