#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

/// What `touch`, `touchStart`, `mouse`, `pointers` and `pointerCount` were until
/// version 2, worked out of the touches as Android tells them. Row 0: the pointers of
/// this frame; rows 1 and 2: each finger, where and whether it is down; row 3: the
/// last touch, where it came down, and the count. A place is two pixels, x and y, each a
/// number in three bytes: in 16 bits Swirl is off by up to 4 of 255.
#pragma se pass size=20x4
#pragma se input self frame=previous
uniform sampler2D before;
uniform vec2 resolution;
// What came since this file was drawn last, the oldest first: x, y, 4 * finger + what
// (0 taken away, 1 comes, 2 is there or moves, 3 goes), seconds since the one before.
#pragma se input touches
uniform vec4 touches[32];
uniform int touchesCount;

vec4 at(float x, float y) { return texture2D(before, (vec2(x, y) + 0.5) / vec2(20.0, 4.0)); }
float number(vec4 c) { return dot(floor(c.rgb * 255.0 + 0.5), vec3(65536.0, 256.0, 1.0)) / 8388608.0 - 0.5; }
vec2 place(float i, float y) { return vec2(number(at(2.0 * i, y)), number(at(2.0 * i + 1.0, y))); }
vec4 keep(vec2 p) {
	float n = clamp(floor(((mod(floor(gl_FragCoord.x), 2.0) < 0.5 ? p.x : p.y) + 0.5) * 8388608.0 + 0.5), 0.0, 16777215.0);
	float r = floor(n / 65536.0), g = floor((n - r * 65536.0) / 256.0);
	return vec4(vec3(r, g, n - r * 65536.0 - g * 256.0) / 255.0, 1.0);
}

void main() {
	vec2 where[10], lifted[10];
	bool down[10];
	bool old = at(5.0, 3.0).r > 0.5; // a new picture is black
	for (int i = 0; i < 10; ++i) {
		where[i] = old ? place(float(i), 1.0) : vec2(0.0);
		down[i] = old && at(2.0 * float(i), 2.0).r > 0.5;
		lifted[i] = vec2(0.0);
	}
	vec2 touch = old ? place(0.0, 3.0) : vec2(0.0), start = old ? place(1.0, 3.0) : vec2(0.0);
	int gone = 0;
	bool first = false;
	for (int e = 0; e < 32; ++e) {
		if (e >= touchesCount) { break; }
		vec2 p = touches[e].xy / resolution;
		float id = floor(touches[e].z / 4.0), did = touches[e].z - 4.0 * id;
		int others = 0;
		for (int i = 0; i < 10; ++i) {
			if (float(i) == id) {
				if (did > 0.5) { where[i] = p; }
				down[i] = did > 0.5 && did < 2.5;
			} else if (down[i]) { ++others; }
		}
		if (did > 0.5 && did < 1.5 && others == 0) { start = p; first = true; }
		if (did > 2.5) {
			if (gone == 10) { for (int i = 0; i < 9; ++i) { lifted[i] = lifted[i + 1]; } gone = 9; }
			for (int i = 0; i < 10; ++i) { if (i == gone) { lifted[i] = p; } }
			++gone;
			if (others == 0) { touch = p; }
		}
		// The first finger that is down is the touch.
		if (did > 0.5) { for (int i = 9; i >= 0; --i) { if (down[i]) { touch = where[i]; } } }
	}
	vec2 list[10];
	int n = 0, held = 0;
	for (int i = 0; i < 10; ++i) { list[i] = vec2(0.0); }
	for (int i = 0; i < 10; ++i) { if (down[i]) { for (int k = 0; k < 10; ++k) { if (k == n) { list[k] = where[i]; } } ++n; } }
	held = n;
	for (int i = 0; i < 10; ++i) { if (i < gone && n < 10) { for (int k = 0; k < 10; ++k) { if (k == n) { list[k] = lifted[i]; } } ++n; } }

	float x = floor(gl_FragCoord.x * 0.5), y = floor(gl_FragCoord.y);
	gl_FragColor = vec4(0.0);
	if (y < 0.5) { for (int i = 0; i < 10; ++i) { if (float(i) == x) { gl_FragColor = keep(list[i]); } } }
	else if (y < 1.5) { for (int i = 0; i < 10; ++i) { if (float(i) == x) { gl_FragColor = keep(where[i]); } } }
	else if (y < 2.5) { for (int i = 0; i < 10; ++i) { if (float(i) == x) { gl_FragColor = vec4(down[i], 0.0, 0.0, 1.0); } } }
	else if (x < 0.5) { gl_FragColor = keep(touch); }
	else if (x < 1.5) { gl_FragColor = keep(start); }
	else if (gl_FragCoord.x < 5.0) { gl_FragColor = vec4(float(n) / 255.0, held > 0, first, 1.0); }
	else { gl_FragColor = vec4(1.0); }
}
