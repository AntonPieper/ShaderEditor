#version 300 es
precision highp float;

/// Where each fish is, one pixel for each. No fish knows the others: it
/// feels in crowd.frag how full the water around it is and which way those
/// in it swim. Change first: Adjust, then FOLLOW and FEAR.

#pragma se pass size=32x32
#pragma se input self frame=previous output=fish
uniform highp sampler2D fishBefore;
#pragma se input self frame=previous output=body
uniform highp sampler2D bodyBefore;
#pragma se input "crowd.frag" frame=previous filter=linear
uniform highp sampler2D crowd;

#include <noise/noise.glsl>
#include "shoal.glsl"

// How many others a fish likes around it.
#pragma se control "Crowding" min=3.0 max=20.0
const float ROOM = 9.0;
const float GATHER = 0.5; // how much it wants that
const float FOLLOW = 5.0; // how much it swims as the others do
const float FEAR = 5.0; // how much it flees from a finger
// How fast it likes to swim, short sides a second.
#pragma se control "Swimming speed" min=0.05 max=0.32
const float CRUISE = 0.16;

uniform vec2 resolution; // 32, 32
uniform float time; // seconds since load
uniform float timeDelta; // seconds since the frame before
uniform highp int frame; // frames drawn since load
uniform int pointerCount; // fingers on the screen, 0..10
uniform vec3 pointers[10]; // where they are, in pixels of this pass

// 16 bits are too coarse for a place that moves slowly: this is 32.
#pragma se output format=rgba32f
layout(location = 0) out vec4 fish; // xy: its place, zw: its speed
#pragma se output format=rg16f
layout(location = 1) out vec4 body; // x: swing of the tail, y: how it bends

void main() {
	vec2 size = corner(crowd);
	if (frame == 0) {
		// They start as a wheel that turns.
		float round = 6.2831853 * hash21(gl_FragCoord.xy);
		float far = 0.45 * sqrt(hash21(gl_FragCoord.yx + 50.0));
		vec2 to = vec2(cos(round), sin(round));
		fish = vec4(0.5 * size + far * to, CRUISE * vec2(-to.y, to.x));
		body = vec4(round, 0.0, 0.0, 0.0);
		return;
	}
	ivec2 me = ivec2(gl_FragCoord.xy);
	vec4 before = texelFetch(fishBefore, me, 0);
	vec2 p = before.xy, v = before.zw;
	float dt = min(timeDelta, 0.03);

	// The water around: rg is the speed of all in it, added up, b how
	// many they are. `fuller` points to where there are more.
	vec2 uv = p / size;
	vec2 cell = 0.16 * FEEL / size;
	vec4 here = texture(crowd, uv);
	vec2 fuller = vec2(
		texture(crowd, uv + vec2(cell.x, 0.0)).b - texture(crowd, uv - vec2(cell.x, 0.0)).b,
		texture(crowd, uv + vec2(0.0, cell.y)).b - texture(crowd, uv - vec2(0.0, cell.y)).b);
	float many = max(here.b, 1.0);

	// Swim there while there is room, away when it is too full; and swim
	// as those around do.
	vec2 push = GATHER * fuller / many * clamp(ROOM - many, -14.0, 4.0);
	push += FOLLOW * (here.rg / many - v);
	// A slow current, so that the shoal goes about.
	float current = 6.2831853 * 2.0 * valueNoise(0.9 * p + 5.0 + 0.13 * time);
	push += 0.12 * vec2(cos(current), sin(current));
	// Back before the edge, for the map ends there: a fish beyond it feels
	// nobody. And away from each finger.
	push += 1.2 * (1.0 - smoothstep(-0.05, 0.15, p) - smoothstep(size - 0.15, size + 0.05, p));
	for (int i = 0; i < 10; ++i) {
		if (i >= pointerCount) break;
		vec2 away = p - pointers[i].xy / resolution * size;
		float far = length(away) + 0.001;
		push += FEAR * away / far * (1.0 - smoothstep(0.0, 0.34, far));
	}

	v += push * dt;
	float fast = length(v) + 1e-5;
	// Frightened it darts, then it calms down.
	v *= mix(1.0, clamp(CRUISE / fast, 0.0, 2.0), 1.0 - exp(-1.6 * dt));
	v *= min(1.0, 0.8 / fast);
	fish = vec4(clamp(p + v * dt, vec2(-0.2), size + 0.2), v);

	// The tail swings faster the faster it swims; the body bends into a
	// curve, by how much the way it goes has turned.
	vec4 was = texelFetch(bodyBefore, me, 0);
	float turn = (before.z * v.y - before.w * v.x) / (fast * fast * max(dt, 0.001));
	body = vec4(mod(was.x + (6.0 + 45.0 * fast) * dt, 6.2831853),
		mix(was.y, clamp(0.25 * turn, -1.0, 1.0), 1.0 - exp(-8.0 * dt)), 0.0, 0.0);
}
