#version 300 es
precision highp float;

/// One fish is a strip of 16 triangles from its nose to its tail, drawn
/// once for each pixel of swim.frag. Here it gets its place and its swing.

#pragma se draw triangle_strip vertices=18 copies=1024 blend=mix
#pragma se input "swim.frag" output=fish
uniform highp sampler2D fish;
#pragma se input "swim.frag" output=body
uniform highp sampler2D body;

#include "shoal.glsl"

const float LENGTH = 0.062; // of a fish, in short sides

uniform vec2 resolution; // size of the picture in pixels
out vec2 skin; // x: 0 the nose .. 1 the tail; y: -1 one side .. 1 the other
flat out float kind; // 0..1, another for each fish

// Half as wide as the fish is at s, 0 its nose, 1 its tail.
float wide(float s) {
	float trunk = 0.17 * sqrt(s) * (1.0 - s) * 2.2;
	return trunk + 0.10 * smoothstep(0.80, 1.0, s);
}

void main() {
	ivec2 me = pixelOf(gl_InstanceID);
	vec4 swim = texelFetch(fish, me, 0);
	vec2 swing = texelFetch(body, me, 0).xy;
	float s = pow(float(gl_VertexID / 2) / 8.0, 1.5); // closer at the round nose
	float side = float(gl_VertexID % 2) * 2.0 - 1.0;

	// The swing runs down the body and grows towards the tail.
	float bend = 0.13 * s * s * sin(swing.x - 4.0 * s) + 0.35 * swing.y * s * s;
	vec2 along = normalize(swim.zw + 1e-6);
	vec2 across = vec2(-along.y, along.x);
	float size = LENGTH * (0.75 + 0.5 * fract(float(gl_InstanceID) * 0.618));
	vec2 p = swim.xy + size * (along * (0.4 - s) + across * (side * wide(s) - bend));

	vec2 screen = resolution / min(resolution.x, resolution.y);
	gl_Position = vec4(2.0 * p / screen - 1.0, 0.0, 1.0);
	skin = vec2(s, side);
	kind = fract(float(gl_InstanceID) * 0.381966);
}
