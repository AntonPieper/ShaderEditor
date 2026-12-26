#version 300 es
precision highp float;
precision highp int;

/// The fingers, remembered. A column a finger; row 0: where it is and where it came
/// down; row 1: how fast it goes, how long it is down, and how it stands (1 comes,
/// 2 is down, 3 goes, 0 is not there); row 2: how often it came, tapped and swiped,
/// so that a file drawn once a second still sees each; row 3: where it was a frame ago.
#pragma se pass size=10x4
#pragma se input self frame=previous
uniform highp usampler2D before;
uniform vec2 resolution;
// What came since this file was drawn last, the oldest first: x, y, 4 * finger + what
// (0 taken away, 1 comes, 2 is there or moves, 3 goes), seconds since the one before.
#pragma se input touches
uniform vec4 touches[32];
uniform int touchesCount;
out uvec4 state;

void main() {
	ivec2 at = ivec2(gl_FragCoord.xy);
	vec4 place = uintBitsToFloat(texelFetch(before, ivec2(at.x, 0), 0));
	vec4 how = uintBitsToFloat(texelFetch(before, ivec2(at.x, 1), 0)); // speed, age, stands
	uvec4 often = texelFetch(before, ivec2(at.x, 2), 0);
	if (how.w == 1.0) { how.w = 2.0; } else if (how.w == 3.0) { how.w = 0.0; }
	vec2 was = place.xy;
	float since = 0.0; // seconds since this finger was heard of
	bool moved = false;
	for (int i = 0; i < touchesCount; ++i) {
		vec4 t = touches[i];
		int what = int(t.z) % 4;
		since += t.w;
		if (int(t.z) / 4 != at.x) { continue; }
		vec2 p = t.xy / resolution;
		if (what == 1) { place = vec4(p, p); how = vec4(0.0, 0.0, 0.0, 1.0); ++often.x; was = p; }
		else if (what == 2) {
			if (how.w == 0.0) { place = vec4(p, p); how = vec4(0.0, 0.0, 0.0, 2.0); was = p; }
			// The speed of the last tenth of a second.
			float share = 1.0 - exp(-since / 0.03);
			how.xy = mix(how.xy, (p - place.xy) / max(since, 1.0e-3), share);
			how.z += since;
			place.xy = p;
			moved = true;
		} else if (what == 3) {
			how.z += since;
			place.xy = p;
			bool far = distance(place.xy * vec2(1.0, 2.0), place.zw * vec2(1.0, 2.0)) > 0.04;
			if (!far && how.z < 0.3) { ++often.y; }
			if (far && length(how.xy) > 0.3) { ++often.z; }
			how.w = 3.0;
		} else { how = vec4(0.0); }
		since = 0.0;
	}
	// Android says nothing of a finger that lies still. No timeDelta here: a file that reads it never rests.
	if (!moved && how.w == 2.0) { how.xy = length(how.xy) < 1.0e-3 ? vec2(0.0) : how.xy * 0.6; }
	state = at.y == 0 ? floatBitsToUint(place) : at.y == 1 ? floatBitsToUint(how) : at.y == 2 ? often : uvec4(floatBitsToUint(was), 0u, 0u);
}
