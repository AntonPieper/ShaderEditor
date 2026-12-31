#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

/// How the phone lies in space, worked out of what its three sensors read: what turns
/// it is added up, what pulls it down and where north is set it right, slowly.
/// Eight pixels: the quaternion, how far the gyroscope is off, and the age. Each is
/// one number in three bytes, so that every phone can keep it.
#pragma se pass size=8x1
#pragma se input self frame=previous
uniform sampler2D before;
// What came since this file was drawn last, the oldest first; w is the seconds since the one before,
// 0 for the first and for the first after a pause.
uniform vec4 gyroscopeReadings[32]; // radians a second; the count is -1 where the phone has no such sensor
uniform int gyroscopeReadingCount;
uniform vec4 accelerometerReadings[32]; // metres a second squared
uniform int accelerometerReadingCount;
uniform vec4 magneticReadings[16]; // microtesla
uniform int magneticReadingCount;

const float LEVEL = 0.3, NORTH = 0.1, LEARN = 0.02; // shares of the way a second
const float FAR = 0.05; // radians a second a gyroscope may be off

float kept(float i) {
	vec3 c = floor(texture2D(before, vec2((i + 0.5) / 8.0, 0.5)).rgb * 255.0 + 0.5);
	return (c.r * 65536.0 + c.g * 256.0 + c.b) / 8388607.0 - 1.0;
}
vec4 keep(float v) {
	float n = floor((clamp(v, -1.0, 1.0) + 1.0) * 8388607.0 + 0.5), r = floor(n / 65536.0), g = floor((n - r * 65536.0) / 256.0);
	return vec4(vec3(r, g, n - r * 65536.0 - g * 256.0) / 255.0, 1.0);
}
vec4 times(vec4 a, vec4 b) { return vec4(a.w * b.xyz + b.w * a.xyz + cross(a.xyz, b.xyz), a.w * b.w - dot(a.xyz, b.xyz)); }
vec3 turned(vec4 q, vec3 v) { return v + 2.0 * cross(q.xyz, cross(q.xyz, v) + q.w * v); }
vec3 upOf(vec4 q) { return turned(vec4(-q.xyz, q.w), vec3(0.0, 0.0, 1.0)); }
vec4 by(vec4 q, vec3 angle) {
	float l = length(angle) * 0.5;
	return normalize(times(q, vec4(angle * (l > 1.0e-4 ? sin(l) / l * 0.5 : 0.5), cos(l))));
}
// The quaternion of three axes: the root is taken of the largest part.
vec4 standing(vec3 e, vec3 n, vec3 u) {
	vec4 s = 1.0 + vec4(e.x - n.y - u.z, n.y - e.x - u.z, u.z - e.x - n.y, e.x + n.y + u.z);
	vec4 q = s.w >= 1.0 ? vec4(u.y - n.z, e.z - u.x, n.x - e.y, s.w)
		: s.x >= s.y && s.x >= s.z ? vec4(s.x, n.x + e.y, e.z + u.x, u.y - n.z)
		: s.y >= s.z ? vec4(n.x + e.y, s.y, u.y + n.z, e.z - u.x)
		: vec4(e.z + u.x, u.y + n.z, s.z, n.x - e.y);
	return normalize(q);
}

void main() {
	vec4 q = vec4(kept(0.0), kept(1.0), kept(2.0), kept(3.0));
	vec3 off = vec3(kept(4.0), kept(5.0), kept(6.0)) * FAR;
	float age = (kept(7.0) + 1.0) * 2.0;
	// Nobody knows how the phone was turned in a gap or a pause.
	for (int i = 0; i < 32; ++i) { if (i < gyroscopeReadingCount && gyroscopeReadings[i].w > 0.25) { age = 0.0; } }
	if (accelerometerReadingCount > 0 && accelerometerReadings[0].w == 0.0) { age = 0.0; }
	bool known = abs(dot(q, q) - 1.0) < 0.1; // a new picture is black, and that is no quaternion
	if (age == 0.0) {
		// The first reading says where down is and where north is. Until then all stays.
		vec3 a = vec3(0.0), m = vec3(0.0);
		for (int i = 0; i < 32; ++i) { if (i < accelerometerReadingCount) { a = accelerometerReadings[i].xyz; } }
		for (int i = 0; i < 16; ++i) { if (i < magneticReadingCount) { m = magneticReadings[i].xyz; } }
		if (dot(a, a) < 1.0) {
			gl_FragColor = gl_FragCoord.x < 7.0 ? texture2D(before, gl_FragCoord.xy / vec2(8.0, 1.0)) : vec4(0.0, 0.0, 0.0, 1.0);
			return;
		}
		vec3 up = normalize(a), east = cross(m, up);
		// Without a compass north is where it was, at first where the phone's top points.
		if (dot(east, east) < 1.0) { east = cross(known ? turned(vec4(-q.xyz, q.w), vec3(0.0, 1.0, 0.0)) : vec3(0.0, 1.0, 0.0), up); }
		if (dot(east, east) < 0.01) { east = cross(abs(up.z) < 0.9 ? vec3(0.0, 0.0, -1.0) : vec3(0.0, 1.0, 0.0), up); }
		east = normalize(east);
		q = standing(east, cross(up, east), up);
		if (!known) { off = vec3(0.0); }
		age = 0.01;
	} else {
		q = normalize(q);
		// For two seconds it is set right quickly, and nothing is learned of the gyroscope.
		bool bare = gyroscopeReadingCount < 0;
		float soon = max(0.0, 1.0 - age * 0.5) * 4.0 + (bare ? 15.0 : 0.0), learn = age < 2.0 ? 0.0 : LEARN;
		for (int i = 0; i < 32; ++i) {
			if (i < gyroscopeReadingCount && gyroscopeReadings[i].w <= 0.25) { q = by(q, (gyroscopeReadings[i].xyz + off) * gyroscopeReadings[i].w); }
			if (i < accelerometerReadingCount) {
				vec4 a = accelerometerReadings[i];
				float pull = max(length(a.xyz), 1.0e-3), h = min(a.w, 0.1);
				vec3 e = cross(a.xyz / pull, upOf(q)) * (bare ? 1.0 : exp(-abs(pull - 9.81))) * min(1.0, h * (LEVEL + soon));
				q = by(q, e);
				off = clamp(off + learn * e, -FAR, FAR);
				age += h;
			}
			if (i < 16) {
				if (i < magneticReadingCount) {
					vec2 m = turned(q, magneticReadings[i].xyz).xy;
					if (dot(m, m) > 25.0) {
						vec3 e = upOf(q) * atan(m.x, m.y == 0.0 ? 1.0e-20 : m.y) * min(1.0, min(magneticReadings[i].w, 0.1) * (NORTH + soon));
						q = by(q, e);
						off = clamp(off + learn * e, -FAR, FAR);
					}
				}
			}
		}
	}
	float x = gl_FragCoord.x;
	gl_FragColor = keep(x < 1.0 ? q.x : x < 2.0 ? q.y : x < 3.0 ? q.z : x < 4.0 ? q.w
		: x < 5.0 ? off.x / FAR : x < 6.0 ? off.y / FAR : x < 7.0 ? off.z / FAR : min(age * 0.5, 2.0) - 1.0);
}
