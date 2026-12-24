// Numbers as shapes: how far a point is from the strokes of a digit.
// Draw it with the width you like, thin or bold, at any size:
//   ink = smoothstep(w + px, w - px, sdNumber(p / size, 3.14, 2) * size)
// A glyph is 1 high and 0.6 wide, its centre at 0,0; the next one
// stands 0.85 further.
//
// From the examples of ShaderEditor, MIT licence.
// Pure functions only: no uniforms, no textures, no precision.

#ifndef LIB_DIGITS_GLSL
#define LIB_DIGITS_GLSL

/// The distance from `p` to the line from `a` to `b`, two different points.
float sdLine(vec2 p, vec2 a, vec2 b) {
	vec2 d = b - a;
	return distance(p, a + d * clamp(dot(p - a, d) / dot(d, d), 0.0, 1.0));
}

/// The distance from `p` to an arc of a circle of radius `r` around 0,0.
/// @param mid the direction of the arc's middle in degrees: 0 right, 90 up
/// @param open degrees to each side of `mid`; from 180 on the circle is whole
float sdArc(vec2 p, float r, float mid, float open) {
	vec2 m = vec2(cos(radians(mid)), sin(radians(mid)));
	vec2 e = vec2(cos(radians(open)), sin(radians(open)));
	vec2 q = vec2(dot(p, m), abs(p.y * m.x - p.x * m.y));
	return q.y * e.x > q.x * e.y && open < 180.0
		? distance(q, r * e) : abs(length(q) - r);
}

/// The distance from `p` to the strokes of one glyph, 1 high and at most 0.6
/// wide, its centre at 0,0.
/// @param glyph 0..9, 10..15 for A..F, 16 for `#`, 17 for `-`
float sdGlyph(vec2 p, float glyph) {
	int g = int(glyph + 0.5);
	if (g == 9) { p = -p; g = 6; } // a 6 on its head
	vec2 top = p - vec2(0.0, 0.22);
	vec2 low = p + vec2(0.0, 0.22);
	vec2 s = vec2(p.x, abs(p.y)); // for what is the same above and below
	if (g == 0) return abs(length(vec2(p.x, max(s.y - 0.22, 0.0))) - 0.28);
	if (g == 1) return min(sdLine(p, vec2(0.08, -0.5), vec2(0.08, 0.5)),
		sdLine(p, vec2(-0.16, 0.3), vec2(0.08, 0.5)));
	if (g == 2) return min(sdArc(top, 0.28, 68.7, 111.3),
		min(sdLine(p, vec2(0.206, 0.031), vec2(-0.28, -0.5)),
			sdLine(p, vec2(-0.28, -0.5), vec2(0.28, -0.5))));
	if (g == 3) return min(sdArc(p - vec2(0.0, 0.26), 0.24, 35.0, 125.0),
		sdArc(p + vec2(0.0, 0.24), 0.26, -35.0, 125.0));
	if (g == 4) return min(sdLine(p, vec2(0.04, 0.5), vec2(-0.3, -0.24)),
		min(sdLine(p, vec2(-0.3, -0.24), vec2(0.3, -0.24)),
			sdLine(p, vec2(0.14, 0.06), vec2(0.14, -0.5))));
	if (g == 5) return min(sdArc(low, 0.28, -8.0, 143.0),
		min(sdLine(p, vec2(-0.198, -0.022), vec2(-0.17, 0.5)),
			sdLine(p, vec2(-0.17, 0.5), vec2(0.23, 0.5))));
	if (g == 6) return min(abs(length(low) - 0.28),
		sdLine(p, vec2(-0.237, -0.072), vec2(0.12, 0.5)));
	if (g == 7) return min(sdLine(p, vec2(-0.28, 0.5), vec2(0.28, 0.5)),
		sdLine(p, vec2(0.28, 0.5), vec2(-0.08, -0.5)));
	if (g == 8) return min(abs(length(p - vec2(0.0, 0.28)) - 0.22),
		abs(length(low) - 0.28));
	if (g == 10) return min(sdLine(vec2(abs(p.x), p.y), vec2(0.0, 0.5), vec2(0.3, -0.5)),
		sdLine(p, vec2(-0.2, -0.17), vec2(0.2, -0.17)));
	if (g == 12) return s.y > 0.22
		? sdArc(s - vec2(0.0, 0.22), 0.28, 100.0, 80.0)
		: min(abs(p.x + 0.28), distance(s, vec2(0.263, 0.316)));
	if (g == 16) return min(
		sdLine(s, vec2(-0.3, 0.16), vec2(0.3, 0.16)),
		min(sdLine(p, vec2(-0.18, -0.4), vec2(-0.08, 0.4)),
			sdLine(p, vec2(0.08, -0.4), vec2(0.18, 0.4))));
	if (g == 17) return sdLine(p, vec2(-0.2, 0.0), vec2(0.2, 0.0));
	// B, D, E and F stand on a stem.
	float d = sdLine(p, vec2(-0.26, -0.5), vec2(-0.26, 0.5));
	if (g == 11) return min(d, min(
		min(sdArc(p - vec2(0.02, 0.26), 0.24, 0.0, 90.0), sdLine(s, vec2(-0.26, 0.5), vec2(0.02, 0.5))),
		min(sdArc(p - vec2(0.02, -0.24), 0.26, 0.0, 90.0), sdLine(p, vec2(-0.26, 0.02), vec2(0.02, 0.02)))));
	if (g == 13) return min(d, min(sdLine(s, vec2(-0.26, 0.5), vec2(0.0, 0.5)),
		min(sdArc(s - vec2(0.0, 0.22), 0.28, 45.0, 45.0), sdLine(s, vec2(0.28, 0.0), vec2(0.28, 0.22)))));
	d = min(d, min(sdLine(p, vec2(-0.26, 0.5), vec2(0.26, 0.5)),
		sdLine(p, vec2(-0.26, 0.02), vec2(0.18, 0.02))));
	return g == 14 ? min(d, sdLine(p, vec2(-0.26, -0.5), vec2(0.26, -0.5))) : d;
}

/// How many digits stand before the point, 1 to 6: 1 for 0.5, 3 for 120.
float wholeDigits(float value) {
	float n = 1.0;
	for (int i = 0; i < 5; ++i) {
		n += step(pow(10.0, float(i + 1)) - 0.001, abs(value));
	}
	return n;
}

/// The distance from `p` to `value`, rounded to `decimals` digits after the
/// point, the middle of its digits at 0,0; a minus sign stands left of them.
/// Up to six digits in all are exact.
float sdNumber(vec2 p, float value, int decimals) {
	float after = float(decimals);
	float unit = floor(pow(10.0, after) + 0.5);
	float n = floor(abs(value) * unit + 0.5); // every digit, as a whole number
	float whole = wholeDigits(n / unit);
	float point = decimals > 0 ? 0.35 : 0.0; // the room of the point

	// Count the places from the right; the point stands between two.
	float x = 0.5 * ((whole + after) * 0.85 + point) - p.x;
	float mark = 1e3;
	if (decimals > 0) {
		mark = distance(vec2(x, p.y), vec2(after * 0.85 + 0.5 * point, -0.5));
		x -= clamp(x - after * 0.85, 0.0, point);
	}
	float place = clamp(floor(x / 0.85), 0.0, whole + after);
	vec2 q = vec2((place + 0.5) * 0.85 - x, p.y);
	if (place > whole + after - 0.5) {
		return value < 0.0 && n > 0.0 ? min(mark, sdGlyph(q, 17.0)) : max(q.x + 0.5, 0.2);
	}
	// The half keeps the division from falling just below a digit.
	float ten = floor(pow(10.0, place) + 0.5);
	float digit = floor((n + 0.5) / ten) - 10.0 * floor((n + 0.5) / (10.0 * ten));
	return min(mark, sdGlyph(q, digit));
}

#endif
