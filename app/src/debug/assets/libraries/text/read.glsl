// Reading a text, in any stage.
// A text is a file read with as=text: row y is its line y, pixel x of the row that line's character x
// (its Unicode number), 0 behind the end.
#ifndef TEXT_READ_GLSL
#define TEXT_READ_GLSL
int lineCount(highp usampler2D text) { return textureSize(text, 0).y; }

// The character at place x of a line, 0 where there is none.
uint letter(highp usampler2D text, int line, int x) {
	ivec2 size = textureSize(text, 0);
	if (x < 0 || line < 0 || x >= size.x || line >= size.y) return 0u;
	return texelFetch(text, ivec2(x, line), 0).r;
}

int lineLength(highp usampler2D text, int line) {
	int none = 0, some = textureSize(text, 0).x;                 // the first place without a character lies between
	for (int i = 0; i < 16 && none < some; i++) {
		int middle = (none + some) / 2;
		if (letter(text, line, middle) == 0u) some = middle; else none = middle + 1;
	}
	return none;
}

// The number that stands n-th in a line, counted from 0, for tables: "12, -3.5; 7" has three. 0.0 if there is none.
float number(highp usampler2D text, int line, int n) {
	int width = textureSize(text, 0).x;
	float value = 0.0, sign = 1.0, place = 0.0;
	bool inside = false;
	for (int x = 0; x <= width; x++) {
		uint c = letter(text, line, x);
		if (c >= 48u && c <= 57u) {
			if (!inside) { inside = true; value = 0.0; place = 0.0; sign = letter(text, line, x - 1) == 45u ? -1.0 : 1.0; }
			if (place == 0.0) value = value * 10.0 + float(c - 48u);
			else { value += float(c - 48u) * place; place *= 0.1; }
		} else if (c == 46u && inside && place == 0.0) place = 0.1;
		else if (inside) {
			if (n == 0) return sign * value;
			n--; inside = false;
		}
	}
	return 0.0;
}
#endif
