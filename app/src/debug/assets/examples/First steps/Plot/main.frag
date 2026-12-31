#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

/// #start #math #graph

// The graph of a function. Change f, see its curve: smoothstep, sin(x),
// 1.0 / x, fract(x), sqrt(x), pow(x, 3.0) ... Touch to read a value.
float f(float x) {
	return smoothstep(0.0, 1.0, x);
}

const vec2 CENTRE = vec2(0.5, 0.5); // the x and y in the middle of the screen
const float SPAN = 2.0; // how much of x or y the short side shows

const vec3 PAPER = vec3(0.055, 0.065, 0.09);
const vec3 LINES = vec3(0.45, 0.55, 0.72);
const vec3 CURVE = vec3(1.0, 0.72, 0.3);

#include <digits/digits.glsl>

uniform vec2 resolution; // size of the surface in pixels
uniform vec4 coveredEdges; // pixels that something lies over: left, bottom, right, top
uniform vec2 touch; // last touch in pixels; 0,0 before any; kept after the finger lifts

// False for infinity and for "not a number", which fails every comparison.
bool exists(float y) {
	return y > -1e6 && y < 1e6;
}

// The distance from p to the curve between x and x + h. A steep curve
// and a jump look the same from afar: both leave a large step. So halve
// the piece, always keeping the half with the larger step: a steep curve
// gets flatter, a jump stays, and is not drawn.
float piece(vec2 p, float x, float h) {
	float a = f(x), b = f(x + h);
	if (!exists(a) || !exists(b)) return 1e3;
	float rise = abs(b - a);
	if (rise > 2.0 * h) {
		float l = x, w = h, fl = a, fr = b;
		for (int i = 0; i < 7; ++i) {
			w *= 0.5;
			float m = f(l + w);
			if (!exists(m)) return 1e3;
			if (abs(m - fl) > abs(fr - m)) { fr = m; } else { l += w; fl = m; }
		}
		if (abs(fr - fl) > 0.5 * rise) return 1e3;
	}
	return sdLine(p, vec2(x, a), vec2(x + h, b));
}

// 1 on a line `d` away and `width` pixels wide.
float stroke(float d, float px, float width) {
	return clamp(0.5 * width + 0.5 - d / px, 0.0, 1.0);
}

void main(void) {
	float px = SPAN / min(resolution.x, resolution.y); // one pixel, in units of x
	vec2 p = CENTRE + (gl_FragCoord.xy - 0.5 * resolution) * px;
	vec2 corner = CENTRE - 0.5 * resolution * px;
	float dp = SPAN / 400.0; // a 400th of the short side, for text and lines
	vec3 color = PAPER;

	// The grid: lines every 1, 2 or 5 times a power of ten, whatever
	// gives about five over the short side, and fainter ones between.
	float ten = pow(10.0, floor(log(SPAN / 4.0) / log(10.0) + 0.001));
	float lead = SPAN / 4.0 / ten;
	float grid = ten * (lead < 1.5 ? 1.0 : lead < 3.5 ? 2.0 : lead < 7.5 ? 5.0 : 10.0);
	vec2 minor = abs(fract(p / grid * 5.0 + 0.5) - 0.5) * grid / 5.0;
	vec2 major = abs(fract(p / grid + 0.5) - 0.5) * grid;
	color = mix(color, LINES, 0.08 * stroke(min(minor.x, minor.y), px, max(1.0, 0.5 * dp / px)));
	color = mix(color, LINES, 0.25 * stroke(min(major.x, major.y), px, max(1.0, 0.7 * dp / px)));
	color = mix(color, LINES, 0.8 * stroke(min(abs(p.x), abs(p.y)), px, 0.6 * dp / px));

	// A light veil between the curve and the x axis: the area under it.
	float y = f(p.x);
	if (exists(y) && p.y * (y - p.y) > 0.0) {
		color += CURVE * 0.1 * clamp(p.y / y, 0.0, 1.0);
	}

	// Numbers where the lines meet the axes; an axis off the screen
	// leaves them at the edge.
	int decimals = grid < 0.0999 ? 2 : grid < 0.999 ? 1 : 0;
	float size = 12.0 * dp;
	vec2 at = floor(p / grid + 0.5) * grid; // the nearest crossing of two lines
	vec2 low = corner + coveredEdges.xy * px + 34.0 * dp;
	vec2 high = 2.0 * CENTRE - corner - coveredEdges.zw * px - 34.0 * dp;
	vec2 axis = clamp(vec2(0.0), low, high);
	float text = 1e3;
	// None at 0, where both axes meet, and none the screen's edge would cut.
	if (abs(at.x) > 0.5 * grid && at.x > low.x - 8.0 * dp && at.x < high.x + 8.0 * dp) {
		text = sdNumber((p - vec2(at.x, axis.y - 15.0 * dp)) / size, at.x, decimals);
	}
	if (abs(at.y) > 0.5 * grid && at.y > low.y - 20.0 * dp && at.y < high.y + 20.0 * dp) {
		text = min(text, sdNumber((p - vec2(axis.x - 20.0 * dp, at.y)) / size, at.y, decimals));
	}
	color = mix(color, LINES * 1.3, stroke(text * size, px, 1.5 * dp / px));

	// The curve: the nearest of the pieces around this pixel.
	float width = max(1.5, 2.6 * dp / px);
	float h = (0.5 * width + 1.0) * px / 3.0;
	float d = 1e3;
	for (int i = -3; i < 3; ++i) {
		d = min(d, piece(p, p.x + float(i) * h, h));
	}
	color = mix(color, CURVE, stroke(d, px, width));

	// The reading: a line at the finger, a dot on the curve, x and y.
	float x = touch == vec2(0.0) ? 0.7 : corner.x + touch.x * px;
	y = f(x);
	if (exists(y)) {
		color = mix(color, vec3(1.0), 0.35 * stroke(abs(p.x - x), px, 0.8 * dp / px));
		float spot = distance(p, vec2(x, y));
		color = mix(color, PAPER, stroke(spot, px, 15.0 * dp / px));
		color = mix(color, vec3(1.0), stroke(spot, px, 10.0 * dp / px));
	}

	// Above, large, because the finger covers the dot: x and y, on a veil
	// that keeps the curve out of the digits, below what covers the top
	// and in the middle of what is free of both sides.
	vec2 q = (p - vec2(CENTRE.x + 0.5 * (coveredEdges.x - coveredEdges.z) * px,
		2.0 * CENTRE.y - corner.y - coveredEdges.w * px - 45.0 * dp)) / (30.0 * dp);
	color = mix(color, PAPER, 0.95 * (1.0 - smoothstep(0.7, 1.4, length(max(abs(q) - vec2(5.0, 0.1), 0.0)))));
	bool left = q.x < 0.0;
	q.x += left ? 4.7 : -1.3; // the letter's middle
	vec2 n = q + vec2(0.0, 0.12);
	float letter = min(left ? sdLine(n, vec2(-0.2, 0.28), vec2(0.2, -0.28)) : sdLine(n, vec2(-0.2, 0.28), vec2(0.0, -0.2)),
		sdLine(n, vec2(0.2, 0.28), left ? vec2(-0.2, -0.28) : vec2(-0.12, -0.5)));
	float value = left ? x : y;
	if (exists(value)) {
		// Fewer decimals for a larger number, so that it fits.
		int places = abs(value) < 10.0 ? 2 : abs(value) < 100.0 ? 1 : 0;
		float width = 0.85 * (wholeDigits(value) + float(places) + (value < 0.0 ? 2.0 : 0.0));
		letter = min(letter, sdNumber(q - vec2(0.75 + 0.5 * width, 0.0), value, places));
	}
	color = mix(color, left ? vec3(0.9) : CURVE, stroke(letter * 30.0 * dp, px, 3.0 * dp / px));
	gl_FragColor = vec4(color, 1.0);
}
