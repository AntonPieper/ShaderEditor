#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

/// The fingers, remembered: a column a finger, a number a pixel, in three bytes, so
/// that every phone can keep it. From the bottom: where it is (x, y), where it came
/// down, where it was a frame ago, how fast it goes, how long it is down, the seconds
/// since it was heard of; how often it came, tapped and swiped, so that a file drawn
/// once a second still sees each; for how many frames it said nothing; where the finger
/// that lifted last came down and where it lifted, which lift of all that was, and how
/// many there were, the same in each column. The fourth
/// byte is how it stands: 2 comes, 3 is down, 4 goes, 1 is not there, 255 in
/// a new picture, which is black; of a lift, 2 if it was in this frame.
#pragma se pass size=10x20
#pragma se input self frame=previous
uniform sampler2D before;
uniform vec2 resolution;
uniform vec2 pictureResolution; // the size of the whole picture
// What came since this file was drawn last, the oldest first: x, y, 4 * finger + what
// (0 taken away, 1 comes, 2 is there or moves, 3 goes), seconds since the one before; -1 ends the list.
uniform vec4 touchEvents[32];

const float ONE = 131072.0; // steps of a place or a time; what is counted has steps of 1
const float NONE = 8388608.0; // kept for 0, so that a speed may be below

vec4 old(float row) { return texture2D(before, vec2(gl_FragCoord.x / 10.0, (row + 0.5) / 20.0)); }
float number(float row) {
	vec4 c = floor(old(row) * 255.0 + 0.5);
	return c.a < 255.0 ? dot(c.rgb, vec3(65536.0, 256.0, 1.0)) - NONE : 0.0;
}
vec2 two(float row) { return vec2(number(row), number(row + 1.0)) / ONE; }
vec3 bytes(float n) {
	n = clamp(floor(n + 0.5) + NONE, 0.0, 16777215.0);
	float r = floor(n / 65536.0), g = floor((n - r * 65536.0) / 256.0);
	return vec3(r, g, n - r * 65536.0 - g * 256.0) / 255.0;
}

void main() {
	vec2 at = two(0.0), from = two(2.0), was = at, speed = two(6.0);
	float age = number(8.0) / ONE, since = number(9.0) / ONE;
	float came = number(10.0), taps = number(11.0), swipes = number(12.0), quiet = number(13.0) + 1.0;
	vec2 liftFrom = two(14.0), liftAt = two(16.0);
	float lift = number(18.0), lifts = number(19.0), now = 1.0;
	float stands = floor(old(0.0).a * 255.0 + 0.5) - 1.0; // 1 comes, 2 is down, 3 goes
	if (stands == 1.0) { stands = 2.0; } else if (stands > 2.5) { stands = 0.0; }
	vec2 wide = pictureResolution / min(pictureResolution.x, pictureResolution.y); // 1 is the short side
	for (int i = 0; i < 32; ++i) {
		vec4 t = touchEvents[i];
		if (t.w < 0.0) { break; }
		float finger = floor(t.z / 4.0), what = t.z - 4.0 * finger;
		since += t.w;
		if (what > 2.5) { ++lifts; }
		if (finger != floor(gl_FragCoord.x)) { continue; }
		vec2 p = t.xy / resolution;
		if (what < 0.5) {
			stands = age = 0.0;
			speed = vec2(0.0);
		} else if (what < 1.5 || (what < 2.5 && stands < 0.5)) {
			at = from = was = p;
			speed = vec2(0.0);
			age = 0.0;
			stands = what;
			if (what < 1.5) { ++came; }
		} else if (stands > 0.5) {
			age += since;
			if (what < 2.5) {
				// The speed of the last tenth of a second.
				speed = mix(speed, (p - at) / max(since, 1.0e-3), 1.0 - exp(-since / 0.03));
			} else {
				if (since > 0.1) { speed = vec2(0.0); } // it lay still
				bool far = length((p - from) * wide) > 0.04;
				if (!far && age < 0.3) { ++taps; }
				if (far && length(speed * wide) > 0.3) { ++swipes; }
				stands = 3.0;
				liftFrom = from;
				liftAt = p;
				lift = lifts;
				now = 2.0;
			}
			at = p;
		}
		since = quiet = 0.0;
	}
	// Android says nothing of a finger that lies still, and some phones skip a frame or two of
	// one that moves. No timeDelta here: a file that reads it never rests.
	quiet = min(quiet, 4.0);
	if (stands == 2.0 && quiet > 3.0) { speed = length(speed) < 1.0e-3 ? vec2(0.0) : speed * 0.6; }
	if (stands != 1.0 && stands != 2.0) { since = 0.0; }
	since = min(since, 60.0);
	age = min(age, 60.0);

	float row = floor(gl_FragCoord.y);
	vec2 pair = row < 2.0 ? at : row < 4.0 ? from : row < 6.0 ? was : row < 8.0 ? speed
		: row < 10.0 ? vec2(age, since) : row < 16.0 ? liftFrom : liftAt;
	float n = row < 10.0 || (row > 13.5 && row < 18.0) ? (mod(row, 2.0) < 0.5 ? pair.x : pair.y) * ONE
		: row < 11.0 ? came : row < 12.0 ? taps : row < 13.0 ? swipes
		: row < 14.0 ? quiet : row < 19.0 ? lift : lifts;
	gl_FragColor = vec4(bytes(n), (row < 14.0 ? stands + 1.0 : now) / 255.0);
}
