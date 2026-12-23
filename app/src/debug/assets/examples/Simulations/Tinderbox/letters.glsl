// An alphabet of strokes. A word is written as its letters' names, as in
// ivec4(_S, _a, _n, _d), as GLSL has no texts.
#ifndef LETTERS_GLSL
#define LETTERS_GLSL

const int _a = 1, _b = 2, _c = 3, _d = 4, _e = 5, _f = 6, _g = 7, _h = 8, _i = 9, _k = 11, _l = 12, _m = 13;
const int _n = 14, _o = 15, _p = 16, _q = 17, _r = 18, _s = 19, _t = 20, _u = 21, _v = 22, _w = 23, _x = 24, _y = 25;
const int _A = 27, _B = 28, _C = 29, _D = 30, _E = 31, _F = 32, _G = 33, _H = 34, _I = 35, _L = 38, _M = 39;
const int _N = 40, _O = 41, _P = 42, _S = 45, _T = 46, _V = 48, _W = 49;
const int _0 = 53, _MINUS = 63, _DEGREE = 64;

// The strokes of a letter are collected here: where we are, from the left
// end of the line it stands on, and how far the nearest stroke is. A
// capital is 1 high, a small letter 0.66.
vec2 pen;
float ink;

void line(float ax, float ay, float bx, float by) {
	vec2 d = vec2(bx - ax, by - ay);
	vec2 p = pen - vec2(ax, ay);
	ink = min(ink, distance(p, d * clamp(dot(p, d) / max(dot(d, d), 1e-4), 0.0, 1.0)));
}

// A part of a circle: `open` degrees to each side of the direction `mid`,
// 0 to the right, 90 up.
void arc(float x, float y, float r, float mid, float open) {
	float a = radians(mid), o = radians(open);
	vec2 p = pen - vec2(x, y);
	vec2 q = vec2(dot(p, vec2(cos(a), sin(a))), abs(p.y * cos(a) - p.x * sin(a)));
	bool past = abs(atan(q.y, q.x)) > o;
	ink = min(ink, past ? distance(q, r * vec2(cos(o), sin(o))) : abs(length(q) - r));
}

void bowl() { arc(0.33, 0.33, 0.33, 0.0, 180.0); }
void stem(float x, float low, float high) { line(x, low, x, high); }
void arch(float x) { arc(x + 0.28, 0.38, 0.28, 90.0, 90.0); stem(x + 0.56, 0.0, 0.38); }

// Draws a letter's strokes, and says how wide it is.
float letter(int c) {
	switch (c) {
	case _a: bowl(); stem(0.66, 0.0, 0.66); return 0.66;
	case _b: bowl(); stem(0.0, 0.0, 1.0); return 0.66;
	case _c: arc(0.33, 0.33, 0.33, 180.0, 130.0); return 0.54;
	case _d: bowl(); stem(0.66, 0.0, 1.0); return 0.66;
	case _e: arc(0.33, 0.33, 0.33, 157.0, 157.0); line(0.0, 0.33, 0.66, 0.33); return 0.66;
	case _f: stem(0.14, 0.0, 0.8); arc(0.34, 0.8, 0.2, 130.0, 50.0); line(0.0, 0.62, 0.34, 0.62); return 0.38;
	case _g: bowl(); stem(0.66, -0.02, 0.66); arc(0.34, -0.02, 0.32, -75.0, 75.0); return 0.66;
	case _h: stem(0.0, 0.0, 1.0); arch(0.0); return 0.56;
	case _i: stem(0.0, 0.0, 0.66); line(0.0, 0.93, 0.0, 0.95); return 0.0;
	case _k: stem(0.0, 0.0, 1.0); line(0.0, 0.22, 0.46, 0.66); line(0.18, 0.39, 0.5, 0.0); return 0.5;
	case _l: stem(0.0, 0.0, 1.0); return 0.0;
	case _m: stem(0.0, 0.0, 0.66); arc(0.22, 0.44, 0.22, 90.0, 90.0); stem(0.44, 0.0, 0.44);
		arc(0.66, 0.44, 0.22, 90.0, 90.0); stem(0.88, 0.0, 0.44); return 0.88;
	case _n: stem(0.0, 0.0, 0.66); arch(0.0); return 0.56;
	case _o: bowl(); return 0.66;
	case _p: bowl(); stem(0.0, -0.32, 0.66); return 0.66;
	case _q: bowl(); stem(0.66, -0.32, 0.66); return 0.66;
	case _r: stem(0.0, 0.0, 0.66); arc(0.28, 0.38, 0.28, 120.0, 60.0); return 0.4;
	case _s: arc(0.22, 0.495, 0.165, 150.0, 120.0); arc(0.22, 0.165, 0.165, -30.0, 120.0); return 0.42;
	case _t: stem(0.14, 0.16, 0.9); arc(0.3, 0.16, 0.16, 225.0, 45.0); line(0.0, 0.64, 0.34, 0.64); return 0.36;
	case _u: stem(0.0, 0.28, 0.66); arc(0.28, 0.28, 0.28, 270.0, 90.0); stem(0.56, 0.0, 0.66); return 0.56;
	case _v: line(0.0, 0.66, 0.27, 0.0); line(0.27, 0.0, 0.54, 0.66); return 0.54;
	case _w: line(0.0, 0.66, 0.21, 0.0); line(0.21, 0.0, 0.42, 0.6); line(0.42, 0.6, 0.63, 0.0); line(0.63, 0.0, 0.84, 0.66); return 0.84;
	case _x: line(0.0, 0.0, 0.48, 0.66); line(0.0, 0.66, 0.48, 0.0); return 0.48;
	case _y: line(0.0, 0.66, 0.28, 0.0); line(0.56, 0.66, 0.16, -0.32); return 0.56;
	case _A: line(0.0, 0.0, 0.4, 1.0); line(0.4, 1.0, 0.8, 0.0); line(0.14, 0.33, 0.66, 0.33); return 0.8;
	case _B: stem(0.0, 0.0, 1.0); line(0.0, 1.0, 0.28, 1.0); line(0.0, 0.53, 0.3, 0.53); line(0.0, 0.0, 0.3, 0.0);
		arc(0.28, 0.765, 0.235, 0.0, 90.0); arc(0.3, 0.265, 0.265, 0.0, 90.0); return 0.57;
	case _C: arc(0.5, 0.5, 0.5, 180.0, 135.0); return 0.84;
	case _D: stem(0.0, 0.0, 1.0); line(0.0, 0.0, 0.26, 0.0); line(0.0, 1.0, 0.26, 1.0); arc(0.26, 0.5, 0.5, 0.0, 90.0); return 0.76;
	case _E: stem(0.0, 0.0, 1.0); line(0.0, 0.0, 0.52, 0.0); line(0.0, 0.52, 0.46, 0.52); line(0.0, 1.0, 0.52, 1.0); return 0.52;
	case _F: stem(0.0, 0.0, 1.0); line(0.0, 0.52, 0.44, 0.52); line(0.0, 1.0, 0.5, 1.0); return 0.5;
	case _G: arc(0.5, 0.5, 0.5, 200.0, 155.0); line(0.56, 0.46, 1.0, 0.46); return 1.0;
	case _H: stem(0.0, 0.0, 1.0); stem(0.7, 0.0, 1.0); line(0.0, 0.52, 0.7, 0.52); return 0.7;
	case _I: stem(0.0, 0.0, 1.0); return 0.0;
	case _L: stem(0.0, 0.0, 1.0); line(0.0, 0.0, 0.48, 0.0); return 0.48;
	case _M: stem(0.0, 0.0, 1.0); line(0.0, 1.0, 0.42, 0.3); line(0.42, 0.3, 0.84, 1.0); stem(0.84, 0.0, 1.0); return 0.84;
	case _N: stem(0.0, 0.0, 1.0); line(0.0, 1.0, 0.7, 0.0); stem(0.7, 0.0, 1.0); return 0.7;
	case _O: arc(0.5, 0.5, 0.5, 0.0, 180.0); return 1.0;
	case _P: stem(0.0, 0.0, 1.0); line(0.0, 1.0, 0.28, 1.0); line(0.0, 0.44, 0.28, 0.44); arc(0.28, 0.72, 0.28, 0.0, 90.0); return 0.56;
	case _S: arc(0.29, 0.75, 0.25, 150.0, 120.0); arc(0.29, 0.25, 0.25, -30.0, 120.0); return 0.56;
	case _T: stem(0.35, 0.0, 1.0); line(0.0, 1.0, 0.7, 1.0); return 0.7;
	case _V: line(0.0, 1.0, 0.38, 0.0); line(0.38, 0.0, 0.76, 1.0); return 0.76;
	case _W: line(0.0, 1.0, 0.28, 0.0); line(0.28, 0.0, 0.55, 0.9); line(0.55, 0.9, 0.82, 0.0); line(0.82, 0.0, 1.1, 1.0); return 1.1;
	case _0: arc(0.28, 0.72, 0.28, 90.0, 90.0); arc(0.28, 0.28, 0.28, 270.0, 90.0); stem(0.0, 0.28, 0.72); stem(0.56, 0.28, 0.72); return 0.56;
	case _0 + 1: stem(0.34, 0.0, 1.0); line(0.1, 0.8, 0.34, 1.0); return 0.56;
	case _0 + 2: arc(0.28, 0.72, 0.28, 69.0, 111.0); line(0.486, 0.531, 0.0, 0.0); line(0.0, 0.0, 0.56, 0.0); return 0.56;
	case _0 + 3: arc(0.28, 0.76, 0.24, 35.0, 125.0); arc(0.28, 0.26, 0.26, -35.0, 125.0); return 0.56;
	case _0 + 4: line(0.32, 1.0, 0.0, 0.26); line(0.0, 0.26, 0.58, 0.26); stem(0.42, 0.0, 0.56); return 0.56;
	case _0 + 5: arc(0.28, 0.3, 0.3, -8.0, 143.0); line(0.07, 0.51, 0.11, 1.0); line(0.11, 1.0, 0.51, 1.0); return 0.56;
	case _0 + 6: arc(0.28, 0.28, 0.28, 0.0, 180.0); line(0.043, 0.428, 0.4, 1.0); return 0.56;
	case _0 + 7: line(0.0, 1.0, 0.56, 1.0); line(0.56, 1.0, 0.2, 0.0); return 0.56;
	case _0 + 8: arc(0.28, 0.77, 0.23, 0.0, 180.0); arc(0.28, 0.27, 0.27, 0.0, 180.0); return 0.56;
	case _0 + 9: arc(0.28, 0.72, 0.28, 0.0, 180.0); line(0.517, 0.572, 0.16, 0.0); return 0.56;
	case _MINUS: line(0.04, 0.46, 0.46, 0.46); return 0.5;
	case _DEGREE: arc(0.14, 0.84, 0.14, 0.0, 180.0); return 0.28;
	}
	return 0.0;
}

#endif
