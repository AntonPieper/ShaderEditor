#version 300 es
precision highp float;

/// How far the planet is turned: a finger takes it along, and it goes on
/// turning when it is let go. Four pixels remember:
/// 0: how far round and how far tipped, 0..1; 1: where the finger was, 0 for
/// none; 2: how fast it turns, 0.5 for not at all; 3: how many fingers
/// there were.

#pragma se pass size=4x1
#pragma se input self frame=previous
uniform sampler2D before;

#include <pack/pack.glsl>

uniform int frame; // frames drawn since load
uniform float timeDelta; // seconds since the frame before
uniform vec2 mouse; // last touch, 0..1 of the screen
uniform int pointerCount; // fingers on the screen now, 0..10
out vec4 kept;

vec2 remembered(int pixel) {
	vec4 c = texelFetch(before, ivec2(pixel, 0), 0);
	return vec2(unpack(c.rg), unpack(c.ba));
}

void main() {
	vec2 turned = frame == 0 ? vec2(0.45, 0.62) : remembered(0);
	vec2 last = frame == 0 ? vec2(0.0) : remembered(1);
	vec2 speed = frame == 0 ? vec2(0.0) : 4.0 * remembered(2) - 2.0; // a second
	vec2 now = pointerCount > 0 ? clamp(mouse, 0.001, 1.0) : vec2(0.0);

	// Where a finger comes or goes, the first one may be another: it is
	// just put down, and has not moved.
	int fingers = int(255.0 * texelFetch(before, ivec2(3, 0), 0).r + 0.5);
	if (pointerCount != fingers) last = vec2(0.0);

	float dt = clamp(timeDelta, 0.001, 0.05);
	if (now.x > 0.0) {
		vec2 moved = last.x > 0.0 ? (now - last) * vec2(-0.45, -0.7) : vec2(0.0);
		turned += moved;
		speed = mix(speed, moved / dt, 0.3);
	} else {
		speed *= exp(-1.2 * dt);
		speed -= speed * step(abs(speed), vec2(0.002)); // and it rests
		turned += speed * dt;
	}
	turned = vec2(fract(turned.x), clamp(turned.y, 0.0, 1.0));

	vec2 keep = gl_FragCoord.x < 1.0 ? turned : gl_FragCoord.x < 2.0 ? now : 0.25 * speed + 0.5;
	kept = vec4(pack(keep.x), pack(keep.y));
	if (gl_FragCoord.x > 3.0) kept.r = float(pointerCount) / 255.0;
}
