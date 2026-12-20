#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

// Coral that grows from seeds into branches. Touch to plant. grow1.frag
// to grow6.frag let it grow; this file takes how much coral there is for
// a height and lights it. Change the two colours first.
#pragma se input "grow6.frag" filter=linear
uniform sampler2D reef;
#pragma se input "rocks.frag" filter=linear
uniform sampler2D rocks;

#include "../lib/pack.glsl"
#include "../lib/noise.glsl"

uniform vec2 resolution; // size of the screen in pixels

const vec3 CORAL = vec3(1.0, 0.46, 0.36);
const vec3 WATER = vec3(0.02, 0.17, 0.24);
const vec3 SUN = vec3(-0.48, 0.67, 0.57); // where the light is, length 1

float height(vec2 at) {
	return smoothstep(0.02, 0.34, unpackTwo(texture2D(reef, at / resolution)).y);
}

// The rocks are domes, 1 at their tops.
float dome(vec2 at) {
	return unpack(texture2D(rocks, at / resolution).xy);
}

void main(void) {
	vec2 at = gl_FragCoord.xy;
	float e = min(resolution.x, resolution.y) / 270.0; // about a cell
	float h = height(at);
	float d = dome(at);

	// How steep it is here: the branches, and the rock under them.
	vec2 branch = vec2(height(at + vec2(e, 0.0)) - height(at - vec2(e, 0.0)),
		height(at + vec2(0.0, e)) - height(at - vec2(0.0, e)));
	vec2 rise = 8.0 * vec2(dome(at + vec2(e, 0.0)) - d, dome(at + vec2(0.0, e)) - d);
	vec3 n = normalize(vec3(-1.6 * branch - rise, 1.0));
	float light = max(dot(n, SUN), 0.0);
	float shine = pow(max(dot(n, normalize(SUN + vec3(0.0, 0.0, 1.0))), 0.0), 40.0);

	// A soft shadow on the ground, from what stands towards the sun.
	float shade = max(height(at + e * vec2(-3.0, 4.0)), height(at + e * vec2(-5.0, 7.0)));
	shade = max(shade, 0.8 * dome(at + e * vec2(-12.0, 17.0)) * (1.0 - d)) * (1.0 - h);
	float stone = smoothstep(0.0, 0.25, d);
	vec3 ground = WATER * (0.4 + 0.9 * at.y / resolution.y);
	ground = mix(ground, (WATER + 0.07) * (0.5 + 1.1 * light), stone) * (1.0 - 0.65 * shade);
	vec3 coral = CORAL * (0.2 + 1.0 * light) * (0.5 + 0.5 * h) + 0.3 * shine;
	vec3 color = mix(ground, coral, smoothstep(0.1, 0.45, h));
	color += (hash21(at) - 0.5) / 255.0;
	gl_FragColor = vec4(color, 1.0);
}
