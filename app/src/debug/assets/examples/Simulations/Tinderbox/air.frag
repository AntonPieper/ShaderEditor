#version 300 es
precision highp float;
precision highp int;

// The air: its pressure and its wind, a pixel for 4 x 4 cells. Where the
// pressure falls the wind blows, and where the wind piles up the pressure
// rises: that makes a bang a wave, which walls throw back.
#pragma se target scale=0.05 fps=60 steps=4

#pragma se input "air.frag" frame=previous
uniform sampler2D air;
#pragma se input "matter.frag" frame=previous
uniform sampler2D matter;
#pragma se input "table.frag"
uniform sampler2D table;
#pragma se input "controls.frag"
uniform sampler2D controls;

#include "air.glsl"
#include "cell.glsl"
#include "table.glsl"
#include "layout.glsl"
#include "controls.glsl"

uniform int frame; // runs since the start

out vec4 pixel;

// How much of the pixel is solid, and the pressure that is made in it.
vec2 inside(ivec2 at) {
	vec2 scale = vec2(textureSize(matter, 0)) / vec2(textureSize(air, 0));
	ivec4 room = roomOf(textureSize(matter, 0));
	vec2 sum = vec2(0.0);
	for (int i = 0; i < 16; ++i) {
		ivec2 cell = ivec2((vec2(at) + (vec2(i & 3, i >> 2) + 0.5) / 4.0) * scale);
		if (!within(cell, room)) {
			sum.x += 1.0;
			continue;
		}
		Cell c = unpack(texelFetch(matter, cell, 0));
		sum.x += float(isSolid(about(c.id, BODY)));
		vec4 burn = about(c.id, BURN);
		if (burn.x == 0.0 || c.data >= LIT) {
			float root = about(c.id, BREAK).w;
			sum.y += root * root;
		}
	}
	return sum / 16.0;
}

// The air beside a pixel. A wall gives back the pressure it gets.
vec3 beside(ivec2 at, vec3 here) {
	if (any(lessThan(at, ivec2(0))) || any(greaterThanEqual(at, textureSize(air, 0)))) {
		return vec3(0.0, 0.0, here.z);
	}
	vec4 there = texelFetch(air, at, 0);
	return there == vec4(0.0) ? vec3(0.0, 0.0, here.z) : vec3(windOf(there), pressureOf(there));
}

void main() {
	ivec2 at = ivec2(gl_FragCoord.xy);
	vec2 filled = inside(at);
	if (filled.x > 0.7) {
		pixel = vec4(0.0); // a wall
		return;
	}
	vec4 old = texelFetch(air, at, 0);
	bool isNew = frame < 4 || readControls().command > ONE_STEP || old == vec4(0.0);
	vec3 here = isNew ? vec3(0.0) : vec3(windOf(old), pressureOf(old));
	if (readControls().paused && readControls().command != ONE_STEP) {
		pixel = packAir(here.xy, here.z);
		return;
	}
	vec3 l = beside(at + ivec2(-1, 0), here), r = beside(at + ivec2(1, 0), here);
	vec3 d = beside(at + ivec2(0, -1), here), u = beside(at + ivec2(0, 1), here);

	vec3 next = mix(here, 0.25 * (l + r + d + u), 0.5);
	next.xy -= 0.25 * vec2(r.z - l.z, u.z - d.z);
	next.z -= 0.25 * (r.x - l.x + u.y - d.y);
	next *= 0.992;
	if (frame % 4 == 0) {
		next.z += 8.0 * filled.y; // once a frame
	}
	pixel = packAir(next.xy, next.z);
}
