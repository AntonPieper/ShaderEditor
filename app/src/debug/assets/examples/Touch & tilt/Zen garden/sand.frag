#version 300 es
precision highp float;

/// The sand. It is not the height that is kept but which way the sand
/// rises, because that is all the light asks for. Two numbers do: rg8.
/// keep=yes has the app keep it, which takes a size that is the same on
/// every pictureResolution.

#pragma se pass size=540x1170

#pragma se input self frame=previous
uniform sampler2D before;
#pragma se input "rake.frag"
uniform sampler2D rake; // where the rake is and was, see there

#include <pack/pack.glsl>
#include "garden.glsl"

uniform vec2 resolution; // size of this pass in pixels

#pragma se output format=rg8 keep=yes initial="seed.frag"
out vec4 slope;

vec2 remembered(int x, int y) {
	vec4 c = texelFetch(rake, ivec2(x, y), 0);
	return vec2(unpack(c.rg), unpack(c.ba));
}

void main() {
	slope = texelFetch(before, ivec2(gl_FragCoord.xy), 0);

	vec2 p = gl_FragCoord.xy / resolution * GARDEN;
	vec2 now = remembered(0, 0) * GARDEN;
	vec2 last = remembered(1, 0) * GARDEN;
	vec2 way = 2.0 * remembered(0, 1) - 1.0;
	vec2 lastWay = 2.0 * remembered(1, 1) - 1.0;
	if (now.x <= 0.0 || last.x <= 0.0 || length(way) < 0.5) {
		return; // no rake, or it has not been pulled yet
	}
	if (length(lastWay) < 0.5) {
		lastWay = way;
	}

	// The rake went over what lies before where it was and behind where
	// it is. `part` is how much of the way it had gone when it was here.
	float passed = dot(p - last, lastWay);
	float left = dot(now - p, way);
	if (passed <= 0.0 || left < 0.0) {
		return;
	}
	// Pulled straight back, the two lines enclose no end of sand.
	if (distance(p, now) > RAKE + distance(now, last)) {
		return;
	}
	float part = passed / (passed + left);
	vec2 along = normalize(mix(lastWay, way, part));
	vec2 across = vec2(-along.y, along.x);
	float u = dot(p - mix(last, now, part), across);
	float under = 1.0 - smoothstep(RAKE - 0.006, RAKE, abs(u));
	slope.rg = mix(slope.rg, 0.5 + 0.5 * groove(u) * across, under);
}
