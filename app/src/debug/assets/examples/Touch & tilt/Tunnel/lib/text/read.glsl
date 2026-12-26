// Reading a text, in any stage.
// A text is a file read with as=text: row y is its line y, pixel x of the row that line's character x
// (its Unicode number), 0 behind the end.
#ifndef TEXT_READ_GLSL
#define TEXT_READ_GLSL

// An older shader builds with this in it, but has none of it.
#if __VERSION__ >= 300
/// How many lines the text has.
int lineCount(highp usampler2D text) { return textureSize(text, 0).y; }

/// The character at place `x` of a line, 0 where there is none.
highp uint letter(highp usampler2D text, int line, int x) {
	ivec2 size = textureSize(text, 0);
	if (x < 0 || line < 0 || x >= size.x || line >= size.y) return 0u;
	return texelFetch(text, ivec2(x, line), 0).r;
}

/// How many characters the line has.
int lineLength(highp usampler2D text, int line) {
	int none = 0, some = textureSize(text, 0).x;                 // the first place without a character lies between
	for (int i = 0; i < 16 && none < some; i++) {
		int middle = (none + some) / 2;
		if (letter(text, line, middle) == 0u) some = middle; else none = middle + 1;
	}
	return none;
}

#endif
#endif
