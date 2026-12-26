// Words from a text and from numbers. A text is a file read with as=text:
// #pragma se input "menu.txt" as=text, then uniform highp usampler2D menu;
// The font is lib/text/font.png, an input too. GLSL ES 3.00, MIT licence.
// A font is a picture of 16 letters a row, each twice as high as wide, letter n in cell n from the left top;
// its red is the distance to the letter's edge, 0.5 on it.
// Places are in line heights from the left bottom corner of a line; a letter is half a line height wide.
#ifndef TEXT_GLSL
#define TEXT_GLSL
#include "read.glsl"

// How much ink the letter c has at q, which runs from 0 to 1 over its cell; pixel is the size of a pixel there.
float glyph(sampler2D font, uint c, vec2 q, float pixel) {
	ivec2 size = textureSize(font, 0);
	uint rows = uint(size.y * 8 / size.x);
	if (c <= 32u || c >= 16u * rows) return 0.0;
	vec2 at = (vec2(c % 16u, c / 16u) + vec2(clamp(q.x, 0.02, 0.98), 1.0 - q.y)) / vec2(16.0, float(rows));
	// A picture's row 0 is its lowest.
	at.y = 1.0 - at.y;
	return clamp(0.5 + (textureLod(font, at, 0.0).r - 0.5) * 0.25 / pixel, 0.0, 1.0);
}

// How much ink one line of a text has at p, 0 to 1.
float ink(highp usampler2D text, int line, sampler2D font, vec2 p) {
	float pixel = fwidth(p.y);
	if (p.x < 0.0 || p.y < 0.0 || p.y >= 1.0) return 0.0;
	return glyph(font, letter(text, line, int(p.x * 2.0)), vec2(fract(p.x * 2.0), p.y), pixel);
}

// The same of a whole text: p counts from its left top corner, down the lines.
float ink(highp usampler2D text, sampler2D font, vec2 p) {
	float pixel = fwidth(p.y);
	if (p.x < 0.0 || p.y < 0.0) return 0.0;
	return glyph(font, letter(text, int(p.y), int(p.x * 2.0)), vec2(fract(p.x * 2.0), 1.0 - fract(p.y)), pixel);
}

// How many letters a whole number has, and its ink at p.
int digits(highp int n) {
	int count = n < 0 ? 2 : 1;
	for (n = abs(n); n > 9; n /= 10) count++;
	return count;
}

float ink(highp int n, sampler2D font, vec2 p) {
	float pixel = fwidth(p.y);
	int x = int(floor(p.x * 2.0)), count = digits(n);
	if (x < 0 || x >= count || p.y < 0.0 || p.y >= 1.0) return 0.0;
	uint c = 45u;                                                // the minus
	if (n >= 0 || x > 0) {
		highp int rest = abs(n);
		for (int i = count - 1; i > x; i--) rest /= 10;
		c = 48u + uint(rest % 10);
	}
	return glyph(font, c, vec2(fract(p.x * 2.0), p.y), pixel);
}
#endif
