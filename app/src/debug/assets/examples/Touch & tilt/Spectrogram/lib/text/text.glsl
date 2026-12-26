// Words from a text. A text is a file read with as=text:
// #pragma se input "menu.txt" as=text, then uniform highp usampler2D menu;
// The font is lib/text/font.png, an input too. It needs #version 300 es in the first line of your shader.
// MIT licence.
// A font is a picture of 16 letters a row, each twice as high as wide, letter n in cell n from the left top;
// its red is the distance to the letter's edge, 0.5 on it.
// Places are in line heights from the left bottom corner of a line; a letter is half a line height wide.
#ifndef TEXT_GLSL
#define TEXT_GLSL

// An older shader builds with this in it, but has none of it.
#if __VERSION__ >= 300
#include "read.glsl"

/// How much ink the letter `c` has at `q`, which runs from 0 to 1 over its cell.
/// @param pixel the size of a pixel there, in cell heights
float glyph(sampler2D font, highp uint c, vec2 q, float pixel) {
	ivec2 size = textureSize(font, 0);
	uint rows = uint(size.y * 8 / size.x);
	if (c <= 32u || c >= 16u * rows) return 0.0;
	vec2 at = (vec2(c % 16u, c / 16u) + vec2(clamp(q.x, 0.02, 0.98), 1.0 - q.y)) / vec2(16.0, float(rows));
	// A picture's row 0 is its lowest.
	at.y = 1.0 - at.y;
	return clamp(0.5 + (textureLod(font, at, 0.0).r - 0.5) * 0.25 / pixel, 0.0, 1.0);
}

/// How much ink one line of a text has at `p`, 0 to 1.
float ink(highp usampler2D text, int line, sampler2D font, vec2 p) {
	float pixel = fwidth(p.y);
	if (p.x < 0.0 || p.y < 0.0 || p.y >= 1.0) return 0.0;
	return glyph(font, letter(text, line, int(p.x * 2.0)), vec2(fract(p.x * 2.0), p.y), pixel);
}

#endif
#endif
